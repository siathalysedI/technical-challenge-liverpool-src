# Egreso estable hacia MongoDB Atlas: VPC propia y Cloud NAT

El servicio de pedidos corre en Cloud Run y habla con MongoDB Atlas. Por defecto
Cloud Run sale a internet por un pool de direcciones regionales compartidas y
dinámicas: la IP cambia y no hay forma de allowlistearla en Atlas sin abrir
`0.0.0.0/0`, que equivale a no tener red de protección. La solución es una VPC
propia con una subred dedicada, un Cloud NAT con IP externa reservada y el
backend enrutando todo su tráfico de salida por ahí. Esa IP fija es la que se
registra en Atlas Network Access.

```mermaid
flowchart LR
  subgraph gcp [Google Cloud - us-central1]
    CR["Cloud Run: pedidos-service"] -->|vpc_access egress ALL_TRAFFIC| SN["Subred pedidos-egress-us-central1<br/>10.20.0.0/26"]
    SN --> NAT["Cloud NAT: pedidos-nat<br/>MANUAL_ONLY"]
    NAT --> IP["IP externa estatica<br/>pedidos-nat-ip 34.123.223.126"]
  end
  IP -->|"27017 / TLS"| ATLAS[("MongoDB Atlas")]
  ATLAS -.->|"Network Access: /32 de la IP"| IP
```

## Recursos declarados

Todo vive en `infra/terraform/network.tf`, dentro del mismo módulo que el resto
de la plataforma.

| recurso Terraform | nombre real | qué hace |
|---|---|---|
| `google_compute_network.pedidos_egress` | `pedidos-egress-vpc` | red dedicada al egreso, sin subredes automáticas |
| `google_compute_subnetwork.pedidos_egress` | `pedidos-egress-us-central1` | `10.20.0.0/26` con acceso privado a Google |
| `google_compute_router.pedidos_nat` | `pedidos-nat-router` | router regional que sostiene el NAT |
| `google_compute_address.pedidos_nat` | `pedidos-nat-ip` | IP externa estática, la única que ve Atlas |
| `google_compute_router_nat.pedidos_nat` | `pedidos-nat` | traducción `MANUAL_ONLY` sobre esa IP, logs solo de error |

En `cloud-run.tf`, solo el backend declara `vpc_access` con
`egress = "ALL_TRAFFIC"`: también el tráfico hacia Atlas sale por el NAT, no
solo el privado. El frontend no necesita egreso dedicado y no lo tiene.

La configuración del NAT es deliberadamente mínima: `MANUAL_ONLY` porque la IP se
reserva y se controla, `LIST_OF_SUBNETWORKS` para no arrastrar otras subredes si
la VPC crece, y `ERRORS_ONLY` en los logs de traducción porque logear cada
conexión a Atlas solo llena Logging sin aportar diagnóstico.

## Coste

Una IP externa reservada y un NAT con una subred pequeña rondan los **5 USD al
mes**: la IP estática se cobra por estar reservada y el NAT por hora de puerta de
enlace más el tráfico procesado, que en este volumen es marginal. Es el precio de
que Atlas pueda cerrar el acceso a una sola dirección; abrir el rango completo
sale más caro en riesgo que en factura.

## Cómo verificarlo

```bash
gcloud compute addresses describe pedidos-nat-ip --region=us-central1 \
  --format='value(address,status)'
# 34.123.223.126	IN_USE

gcloud compute routers get-status pedidos-nat-router --region=us-central1
# natStatus[0].userAllocatedNatIps = 34.123.223.126

gcloud compute routers nats describe pedidos-nat \
  --router=pedidos-nat-router --region=us-central1 \
  --format='value(natIpAllocateOption,sourceSubnetworkIpRangesToNat)'
# MANUAL_ONLY	LIST_OF_SUBNETWORKS

terraform output nat_egress_ip
```

El estado `IN_USE` de la dirección confirma que el NAT la tomó; si el router no
lista la IP en `userAllocatedNatIps`, la cadena está rota aunque los recursos
existan.

## Por qué no `0.0.0.0/0`

Permitir cualquier origen en Atlas elimina la última barrera entre la base de
datos y el internet abierto: basta una cadena de conexión filtrada para que el
cluster quede expuesto. El NAT con IP fija permite registrar únicamente el `/32`
de `34.123.223.126` y mantener el resto cerrado.

## Estado a esta fecha

La cadena está cerrada y en producción: los recursos de red —VPC, subred, router,
NAT y dirección— están aplicados y verificados contra la API, el backend desplegado
en Cloud Run ya declara `vpc_access` con egress directo (`ALL_TRAFFIC`), y la IP
NAT `34.123.223.126/32` está dada de alta en la Project IP Access List de Atlas.
Todo el tráfico saliente de `pedidos-service` pasa por el NAT y Atlas solo acepta
conexiones desde ese `/32`.

### Arranque en frío y hueco de egreso

Con egress directo quedó documentada la única incidencia que introduce: al arrancar
una revisión, la instancia de Cloud Run se levanta antes de que Direct VPC egress y
Cloud NAT estén operativos, y durante ese intervalo —del orden de 30 segundos a un
minuto— las conexiones a Atlas fallan. Es un hueco de egress de arranque en frío,
no un problema de la red en sí.

La mitigación aplicada es doble:

1. La startup probe apunta a `/actuator/health/liveness` en lugar de
   `/actuator/health`: la sonda no depende de que el pool de Mongo esté listo, así
   la revisión no muere durante el hueco.
2. El timeout de Mongo se amplió a 120 segundos en el perfil cloud
   (`application-cloud.yml` y la configuración del cliente Mongo), suficiente para
   cruzar el intervalo sin reintentos a nivel de aplicación.

### Alternativa evaluada y descartada

La otra opción era un conector de Serverless VPC Access, que elimina el hueco de
raíz porque la instancia arranca con la red ya lista. Se evaluó y se **descartó
definitivamente**: añade unos 17 USD al mes de coste fijo, frente a la mitigación
actual que resuelve el problema a coste cero. El conector no forma parte del
requerimiento del challenge; la mitigación startup probe `/actuator/health/liveness`
+ timeout Mongo 120 s es la solución definitiva.
