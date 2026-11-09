package com.liverpool.pedidos.pedido.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.mongodb.client.MongoClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deriva del contrato detenida en el build: cada respuesta HTTP se contrasta
 * contra el mismo docs/03--CONTRATOS/openapi.yaml que consumen los canales, no
 * contra una copia de sus campos. El documento se lee al vuelo y el validador
 * recorre required, type, enum, items y $ref de components/schemas, así que un
 * cambio en el contrato sin cambio en el servicio (o al revés) pone el verify en
 * rojo. Los opcionales que el servicio emite como null se tratan como ausentes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ContractValidationIT {

    private static final String PROBLEMA_JSON = "application/problem+json";
    private static final String REF_ESQUEMA = "#/components/schemas/";
    private static final MediaType MEDIA_PROBLEMA = MediaType.valueOf(PROBLEMA_JSON);

    @Container
    @ServiceConnection
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    @Autowired
    private MongoClient mongoClient;

    private static Map<String, Map<String, Object>> esquemas;

    @Autowired
    private TestRestTemplate rest;

    @BeforeAll
    static void cargarElContrato() throws IOException {
        try (InputStream entrada = Files.newInputStream(rutaDelContrato())) {
            esquemas = esquemasDe(new Yaml().load(entrada));
        }
    }

    @Test
    void elAltaDevuelveElPedidoConLaFormaDelContrato() {
        ResponseEntity<JsonNode> respuesta = crear();

        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(respuesta.getHeaders().getLocation()).isNotNull();
        assertThat(respuesta.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        conformeAlContrato(respuesta.getBody(), "Pedido", "pedido");

        JsonNode pedido = respuesta.getBody();
        assertThat(pedido.path("estado").asText()).isEqualTo("CREADO");
        assertThat(pedido.path("canal").asText()).isEqualTo("APP");
        assertThat(pedido.path("version").asLong()).isEqualTo(1L);
        assertThat(pedido.path("total").decimalValue()).isEqualByComparingTo("2298.00");
    }

    @Test
    void laConsultaPorIdDevuelveElPedidoConLaFormaDelContrato() {
        String id = crear().getBody().path("id").asText();

        ResponseEntity<JsonNode> respuesta = rest.getForEntity("/pedidos/" + id, JsonNode.class);

        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(respuesta.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        conformeAlContrato(respuesta.getBody(), "Pedido", "pedido");
        assertThat(respuesta.getBody().path("id").asText()).isEqualTo(id);
    }

    @Test
    void laTransicionNoAutorizadaDevuelveElProblemaDelContrato() {
        String id = crear().getBody().path("id").asText();

        ResponseEntity<JsonNode> respuesta = rest.exchange("/pedidos/" + id + "/estado", HttpMethod.PATCH,
                new HttpEntity<>("{\"estado\":\"ENTREGADO\",\"versionEsperada\":1}", json()), JsonNode.class);

        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(respuesta.getHeaders().getContentType()).isEqualTo(MEDIA_PROBLEMA);
        conformeAlContrato(respuesta.getBody(), "Problema", "problema");
        assertThat(respuesta.getBody().path("status").asInt()).isEqualTo(422);
    }

    @Test
    void laBusquedaDevuelveElSobrePaginadoDelContrato() {
        String clienteId = "c-" + UUID.randomUUID();
        crear(clienteId);

        ResponseEntity<JsonNode> respuesta =
                rest.getForEntity("/pedidos?clienteId={c}", JsonNode.class, clienteId);

        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(respuesta.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        conformeAlContrato(respuesta.getBody(), "PaginaPedidos", "pagina");

        JsonNode pagina = respuesta.getBody();
        assertThat(pagina.path("page").asInt()).isZero();
        assertThat(pagina.path("size").asInt()).isEqualTo(20);
        assertThat(pagina.path("totalElements").asLong()).isEqualTo(1L);
        assertThat(pagina.path("content").get(0).path("clienteId").asText()).isEqualTo(clienteId);
    }

    /** Control negativo: un cuerpo fuera de contrato tiene que dejar fallos, o el resto de la clase no probaría nada. */
    @Test
    void elValidadorRechazaUnPedidoFueraDelContrato() throws Exception {
        JsonNode roto = new com.fasterxml.jackson.databind.ObjectMapper().readTree("""
                {"id":"p-1","canal":"TIENDA","estado":"PERDIDO","lineas":[{"sku":"1","cantidad":0}],\
                "version":"uno"}""");
        List<String> fallos = new ArrayList<>();

        validar(roto, esquemas.get("Pedido"), "pedido", fallos);

        assertThat(fallos).anySatisfy(fallo -> assertThat(fallo).contains("falta el campo obligatorio clienteId"));
        assertThat(fallos).anySatisfy(fallo -> assertThat(fallo).contains("pedido.canal: valor TIENDA"));
        assertThat(fallos).anySatisfy(fallo -> assertThat(fallo).contains("pedido.estado: valor PERDIDO"));
        assertThat(fallos).anySatisfy(fallo -> assertThat(fallo).contains("pedido.version: se esperaba integer"));
    }

    private ResponseEntity<JsonNode> crear() {
        return crear("c-" + UUID.randomUUID());
    }

    private ResponseEntity<JsonNode> crear(String clienteId) {
        String cuerpo = """
                {"clienteId":"%s","canal":"APP","tiendaId":"t-0231","lineas":[\
                {"sku":"1801234567890","cantidad":1,"precio":1299.00},\
                {"sku":"1809876543210","cantidad":2,"precio":499.50}]}""".formatted(clienteId);
        HttpHeaders cabeceras = json();
        cabeceras.set("Idempotency-Key", UUID.randomUUID().toString());
        return rest.exchange("/pedidos", HttpMethod.POST, new HttpEntity<>(cuerpo, cabeceras), JsonNode.class);
    }

    private static HttpHeaders json() {
        HttpHeaders cabeceras = new HttpHeaders();
        cabeceras.setContentType(MediaType.APPLICATION_JSON);
        return cabeceras;
    }

    private void conformeAlContrato(JsonNode cuerpo, String nombre, String contexto) {
        assertThat(esquemas).as("openapi.yaml declara components/schemas/%s", nombre).containsKey(nombre);
        List<String> fallos = new ArrayList<>();
        validar(cuerpo, esquemas.get(nombre), contexto, fallos);
        assertThat(fallos).as("respuesta conforme a openapi.yaml#%s%s", REF_ESQUEMA, nombre).isEmpty();
    }

    /** Recorre el subconjunto del contrato que describe la forma: $ref, type, enum, required, properties, items y format. */
    private static void validar(JsonNode valor, Object definicion, String ruta, List<String> fallos) {
        if (!(definicion instanceof Map<?, ?> esquema)) {
            return;
        }
        if (esquema.get("$ref") instanceof String referencia) {
            validar(valor, esquemas.get(referencia.substring(REF_ESQUEMA.length())), ruta, fallos);
            return;
        }
        if (valor == null || valor.isNull()) {
            return;
        }
        String tipo = (String) esquema.get("type");
        if (tipo != null && !tipoCorrecto(tipo, esquema, valor)) {
            fallos.add(ruta + ": se esperaba " + tipo + " y llegó " + valor.getNodeType());
            return;
        }
        if (esquema.get("enum") instanceof List<?> permitidos && !permitidos.contains(valor.asText())) {
            fallos.add(ruta + ": valor " + valor.asText() + " fuera de " + permitidos);
        }
        if (!valor.isObject()) {
            if (esquema.get("items") instanceof Map<?, ?> items) {
                for (int indice = 0; indice < valor.size(); indice++) {
                    validar(valor.get(indice), items, ruta + "[" + indice + "]", fallos);
                }
            }
            return;
        }
        if (esquema.get("required") instanceof List<?> obligatorios) {
            for (Object campo : obligatorios) {
                JsonNode hijo = valor.get((String) campo);
                if (hijo == null || hijo.isNull()) {
                    fallos.add(ruta + ": falta el campo obligatorio " + campo);
                }
            }
        }
        if (esquema.get("properties") instanceof Map<?, ?> propiedades) {
            propiedades.forEach((nombre, subesquema) ->
                    validar(valor.get((String) nombre), subesquema, ruta + "." + nombre, fallos));
        }
    }

    private static boolean tipoCorrecto(String tipo, Map<?, ?> esquema, JsonNode valor) {
        return switch (tipo) {
            case "object" -> valor.isObject();
            case "array" -> valor.isArray();
            case "string" -> valor.isTextual() && formatoCorrecto(esquema, valor);
            case "integer" -> valor.isIntegralNumber();
            case "number" -> valor.isNumber();
            case "boolean" -> valor.isBoolean();
            default -> true;
        };
    }

    private static boolean formatoCorrecto(Map<?, ?> esquema, JsonNode valor) {
        if (!"date-time".equals(esquema.get("format"))) {
            return true;
        }
        try {
            Instant.parse(valor.asText());
            return true;
        } catch (RuntimeException noEsFecha) {
            return false;
        }
    }

    private static Path rutaDelContrato() {
        for (Path raiz = Path.of("").toAbsolutePath(); raiz != null; raiz = raiz.getParent()) {
            Path candidato = raiz.resolve("docs/03--CONTRATOS/openapi.yaml");
            if (Files.exists(candidato)) {
                return candidato;
            }
        }
        throw new IllegalStateException("no se encontró docs/03--CONTRATOS/openapi.yaml sobre el directorio de trabajo");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> esquemasDe(Map<String, Object> documento) {
        Map<String, Object> componentes = (Map<String, Object>) documento.get("components");
        return (Map<String, Map<String, Object>>) componentes.get("schemas");
    }
    @AfterAll
    void cerrarMongoClient() {
        // Cerrar el MongoClient para detener el monitor thread antes de que
        // Testcontainers detenga el contenedor (evita MongoSocketReadException en logs)
        if (mongoClient != null) {
            mongoClient.close();
        }
    }

}
