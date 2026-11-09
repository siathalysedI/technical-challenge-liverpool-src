package com.liverpool.pedidos.pedido.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.api.gax.core.NoCredentialsProvider;import com.google.cloud.pubsub.v1.SubscriptionAdminClient;
import com.google.cloud.pubsub.v1.SubscriptionAdminSettings;
import com.google.cloud.pubsub.v1.TopicAdminClient;
import com.google.cloud.pubsub.v1.TopicAdminSettings;
import com.google.cloud.pubsub.v1.stub.GrpcSubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStubSettings;
import com.google.pubsub.v1.AcknowledgeRequest;
import com.google.pubsub.v1.PullRequest;
import com.google.pubsub.v1.PullResponse;
import com.google.pubsub.v1.PushConfig;
import com.google.pubsub.v1.ReceivedMessage;
import com.google.pubsub.v1.SubscriptionName;
import com.google.pubsub.v1.TopicName;
import com.mongodb.client.model.Filters;
import com.liverpool.pedidos.pedido.adapter.out.mongo.OutboxDocument;
import com.liverpool.pedidos.pedido.adapter.out.pubsub.OutboxRelay;
import com.liverpool.pedidos.pedido.application.BandejaOutbox;
import com.liverpool.pedidos.pedido.application.CambiarEstadoService;
import com.liverpool.pedidos.pedido.application.CrearPedidoService;
import com.liverpool.pedidos.pedido.application.RegistroOutbox;
import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import com.mongodb.client.MongoClient;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Punto de unión del broker con el servicio, contra el emulador de Pub/Sub: el
 * relay publica lo pendiente de la bandeja y solo lo marca cuando el broker
 * confirma; el consumidor que recibe ese mismo mensaje aplica el efecto una sola
 * vez, y el reenvío del mismo eventoId se ackea sin repetirlo. El tope de cinco
 * intentos del relay se verifica en la bandeja: el registro agotado deja de
 * entregarse pero no se borra, queda a la vista para el runbook.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PubSubIntegrationIT {

    private static final String PROYECTO = "liverpool-pedidos-it";
    private static final String TOPICO_CREADO = "pedidos.creado";
    private static final String TOPICO_ESTADO = "pedidos.estado-cambiado";
    private static final String SUSCRIPCION_ESTADO = "pedidos-estado-cambiado-it";
    private static final String RUTA_PUSH = "/eventos/estado-cambiado";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant T0 = Instant.parse("2026-11-07T18:42:10Z");

    @Container
    @ServiceConnection
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    @Container
    static final GenericContainer<?> EMULADOR = new GenericContainer<>(
            DockerImageName.parse("gcr.io/google.com/cloudsdktool/cloud-sdk:emulators"))
            .withExposedPorts(8085)
            .withCommand("gcloud", "beta", "emulators", "pubsub", "start",
                    "--project=" + PROYECTO, "--host-port=0.0.0.0:8085")
            .waitingFor(Wait.forLogMessage(".*Server started, listening on 8085.*", 1)
                    .withStartupTimeout(Duration.ofMinutes(5)));

    @Autowired
    private CrearPedidoService crear;

    @Autowired
    private CambiarEstadoService cambiar;

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private BandejaOutbox bandeja;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private MongoClient mongoClient;

    @Autowired
    private TestRestTemplate rest;

    static String endpoint() {
        EMULADOR.start();
        return EMULADOR.getHost() + ":" + EMULADOR.getMappedPort(8085);
    }

    @DynamicPropertySource
    static void propiedadesDelEmulador(DynamicPropertyRegistry registro) {
        registro.add("pedidos.pubsub.project-id", () -> PROYECTO);
        registro.add("pedidos.pubsub.emulator-host", PubSubIntegrationIT::endpoint);
    }

    @BeforeAll
    static void crearTopicosYSuscripcion() throws IOException {
        try (TopicAdminClient admin = topicos()) {
            admin.createTopic(TopicName.of(PROYECTO, TOPICO_CREADO));
            admin.createTopic(TopicName.of(PROYECTO, TOPICO_ESTADO));
        }
        try (SubscriptionAdminClient admin = suscripciones()) {
            admin.createSubscription(SubscriptionName.of(PROYECTO, SUSCRIPCION_ESTADO),
                    TopicName.of(PROYECTO, TOPICO_ESTADO), PushConfig.getDefaultInstance(), 10);
        }
    }

    private static TopicAdminClient topicos() throws IOException {
        return TopicAdminClient.create(TopicAdminSettings.newBuilder()
                .setEndpoint(endpoint())
                .setCredentialsProvider(NoCredentialsProvider.create())
                .setTransportChannelProvider(TopicAdminSettings.defaultGrpcTransportProviderBuilder()
                        .setChannelConfigurator(canal -> canal.usePlaintext())
                        .build())
                .build());
    }

    private static SubscriptionAdminClient suscripciones() throws IOException {
        return SubscriptionAdminClient.create(SubscriptionAdminSettings.newBuilder()
                .setEndpoint(endpoint())
                .setCredentialsProvider(NoCredentialsProvider.create())
                .setTransportChannelProvider(SubscriptionAdminSettings.defaultGrpcTransportProviderBuilder()
                        .setChannelConfigurator(canal -> canal.usePlaintext())
                        .build())
                .build());
    }

    private static List<LineaPedido> lineas() {
        return List.of(new LineaPedido("1801234567890", 1, Money.de(new BigDecimal("1299.00"))));
    }

    private static String clave() {
        return UUID.randomUUID().toString();
    }

    private static String cliente() {
        return "c-" + UUID.randomUUID();
    }

    private List<OutboxDocument> eventosDe(String pedidoId) {
        return mongo.find(new Query(Criteria.where("pedidoId").is(pedidoId)), OutboxDocument.class);
    }

    /** Toma el único mensaje que espera en la suscripción y lo ackea como haría el push. */
    private static ReceivedMessage recibir() throws Exception {
        SubscriberStub stub = GrpcSubscriberStub.create(SubscriberStubSettings.newBuilder()
                .setEndpoint(endpoint())
                .setCredentialsProvider(NoCredentialsProvider.create())
                .setTransportChannelProvider(SubscriberStubSettings.defaultGrpcTransportProviderBuilder()
                        .setChannelConfigurator(canal -> canal.usePlaintext())
                        .build())
                .build());
        try {
            String suscripcion = SubscriptionName.of(PROYECTO, SUSCRIPCION_ESTADO).toString();
            long limite = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (true) {
                PullResponse respuesta = stub.pullCallable().call(PullRequest.newBuilder()
                        .setSubscription(suscripcion)
                        .setMaxMessages(10)
                        .setReturnImmediately(true)
                        .build());
                if (respuesta.getReceivedMessagesCount() > 0) {
                    ReceivedMessage recibido = respuesta.getReceivedMessages(0);
                    stub.acknowledgeCallable().call(AcknowledgeRequest.newBuilder()
                            .setSubscription(suscripcion)
                            .addAckIds(recibido.getAckId())
                            .build());
                    return recibido;
                }
                assertThat(System.nanoTime())
                        .as("el mensaje del relay llega a la suscripción")
                        .isLessThan(limite);
                Thread.sleep(200);
            }
        } finally {
            stub.shutdown();
        }
    }

    /** Envía el sobre al endpoint de push tal como lo entrega Pub/Sub (data en Base64). */
    private int push(JsonNode sobre) {
        String data = Base64.getEncoder().encodeToString(sobre.toString().getBytes(StandardCharsets.UTF_8));
        String cuerpo = "{\"message\":{\"data\":\"" + data + "\",\"messageId\":\"m-it\"},"
                + "\"subscription\":\"projects/" + PROYECTO + "/subscriptions/" + SUSCRIPCION_ESTADO + "\"}";
        HttpHeaders cabeceras = new HttpHeaders();
        cabeceras.setContentType(MediaType.APPLICATION_JSON);
        return rest.postForEntity(RUTA_PUSH, new HttpEntity<>(cuerpo, cabeceras), Void.class)
                .getStatusCode().value();
    }

    private long procesados(String eventoId) {
        return mongo.getCollection("pedidos_eventos_procesados")
                .countDocuments(Filters.eq("_id", eventoId));
    }

    @Test
    void elRelayPublicaElEstadoCambiadoYLoMarcaTrasLaConfirmacionDelBroker() throws Exception {
        Pedido pedido = crear.crear(clave(), cliente(), Canal.APP, "t-0231", lineas(), T0);
        cambiar.cambiar(pedido.id(), EstadoPedido.PAGADO, 1L, T0.plusSeconds(5));

        relay.publicarPendientes();

        assertThat(eventosDe(pedido.id()))
                .as("todo lo publicado queda marcado y nada pendiente tras la confirmación")
                .allMatch(evento -> evento.getProcesadoAt() != null);

        ReceivedMessage recibido = recibir();
        JsonNode sobre = JSON.readTree(recibido.getMessage().getData().toStringUtf8());
        assertThat(sobre.path("tipoEvento").asText()).isEqualTo("EstadoCambiado");
        assertThat(sobre.path("pedidoId").asText()).isEqualTo(pedido.id());
        assertThat(sobre.path("version").asLong()).isEqualTo(2L);
        assertThat(sobre.path("data").path("estadoNuevo").asText()).isEqualTo("PAGADO");

        assertThat(push(sobre)).isEqualTo(200);
        assertThat(procesados(sobre.path("eventoId").asText())).isEqualTo(1L);
    }

    @Test
    void elReenvioDelMismoEventoNoDuplicaElEfecto() throws Exception {
        Pedido pedido = crear.crear(clave(), cliente(), Canal.APP, "t-0231", lineas(), T0);
        cambiar.cambiar(pedido.id(), EstadoPedido.PAGADO, 1L, T0.plusSeconds(5));

        OutboxDocument cambio = eventosDe(pedido.id()).stream()
                .filter(evento -> "EstadoCambiado".equals(evento.getTipoEvento()))
                .findFirst()
                .orElseThrow();
        JsonNode sobre = JSON.valueToTree(cambio.getPayload());
        String eventoId = sobre.path("eventoId").asText();

        assertThat(push(sobre)).isEqualTo(200);
        assertThat(push(sobre)).isEqualTo(200);

        assertThat(procesados(eventoId)).as("el duplicado se ackea sin volver a aplicarse").isEqualTo(1L);
    }

    @Test
    void trasCincoIntentosFallidosElRelayDejaDeReintentarYElRegistroQuedaALaVista() {
        OutboxDocument agotado = outboxDePrueba(5);
        OutboxDocument enCurso = outboxDePrueba(4);

        List<RegistroOutbox> pendientes = bandeja.pendientes(50);

        assertThat(pendientes).extracting(RegistroOutbox::id)
                .contains(enCurso.getId())
                .doesNotContain(agotado.getId());
        assertThat(mongo.findById(agotado.getId(), OutboxDocument.class))
                .as("agotados los intentos el registro no se borra: queda a la vista")
                .isNotNull();
    }

    private OutboxDocument outboxDePrueba(int intentos) {
        String pedidoId = "p-it-" + UUID.randomUUID();
        OutboxDocument documento = new OutboxDocument();
        documento.setId("ob-it-" + UUID.randomUUID());
        documento.setEventoId(UUID.randomUUID().toString());
        documento.setTipoEvento("EstadoCambiado");
        documento.setPedidoId(pedidoId);
        documento.setAggregateVersion(2L);
        Map<String, Object> sobre = new LinkedHashMap<>();
        sobre.put("eventoId", documento.getEventoId());
        sobre.put("tipoEvento", "EstadoCambiado");
        sobre.put("pedidoId", pedidoId);
        sobre.put("version", 2L);
        documento.setPayload(sobre);
        documento.setCreadoEn(Instant.now());
        documento.setIntentoPublicacion(intentos);
        mongo.insert(documento);
        return documento;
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
