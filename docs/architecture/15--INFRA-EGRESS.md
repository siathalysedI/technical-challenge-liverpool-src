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

Los recursos de red —VPC, subred, router, NAT y dirección— están aplicados y
verificados contra la API. **El servicio todavía no enruta por ellos**: la
revisión desplegada de `pedidos-service` aún no tiene `vpc_access` en su estado
(`terraform.tfstate` muestra la lista vacía), porque falta aplicar el cambio de
`cloud-run.tf`. Los dos pasos que cierran la cadena son:

1. `terraform apply` del módulo para que la nueva revisión del backend salga por
   el NAT.
2. Alta del `/32` `34.123.223.126/32` en Atlas Network Access.

Hasta que ambos ocurran, el egreso del servicio sigue por las IPs dinámicas de
Google. Está documentado así a propósito: la red está lista, la ruta del servicio
no.
