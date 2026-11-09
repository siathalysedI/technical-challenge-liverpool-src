package com.liverpool.pedidos.pedido.infrastructure;

import com.liverpool.pedidos.pedido.adapter.out.mongo.OutboxDocument;
import com.liverpool.pedidos.pedido.adapter.out.mongo.PedidoDocument;
import com.liverpool.pedidos.pedido.application.CambiarEstadoService;
import com.liverpool.pedidos.pedido.application.ConflictoIdempotenciaException;
import com.liverpool.pedidos.pedido.application.ConflictoVersionException;
import com.liverpool.pedidos.pedido.application.CrearPedidoService;
import com.liverpool.pedidos.pedido.application.PedidoRepository;
import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import com.mongodb.client.MongoClient;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * La bandeja de salida contra Mongo real: ningún cambio guardado se queda sin su
 * evento y ningún cambio rechazado deja evento suelto (ADR-003). El orden de las
 * dos escrituras es el que sostiene esa garantía en M0: primero el pedido
 * condicionado por versión, después el evento.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OutboxAtomicityIT {

    private static final Instant T0 = Instant.parse("2026-11-07T18:42:10Z");

    @Container
    @ServiceConnection
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    @Autowired
    private CrearPedidoService crear;

    @Autowired
    private CambiarEstadoService cambiar;

    @Autowired
    private PedidoRepository pedidos;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private MongoClient mongoClient;

    private static List<LineaPedido> lineas() {
        return List.of(new LineaPedido("1801234567890", 1, Money.de(new BigDecimal("1299.00"))),
                new LineaPedido("1809876543210", 2, Money.de(new BigDecimal("499.50"))));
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

    @Test
    @SuppressWarnings("unchecked")
    void elAltaDejaUnUnicoEventoPedidoCreadoEnLaBandeja() {
        Pedido pedido = crear.crear(clave(), cliente(), Canal.APP, "t-0231", lineas(), T0);

        List<OutboxDocument> eventos = eventosDe(pedido.id());
        assertThat(eventos).hasSize(1);

        OutboxDocument evento = eventos.get(0);
        assertThat(evento.getTipoEvento()).isEqualTo("PedidoCreado");
        assertThat(evento.getAggregateVersion()).isEqualTo(1L);
        assertThat(evento.getProcesadoAt()).as("pendiente de publicar").isNull();
        assertThat(evento.getIntentoPublicacion()).isZero();

        Map<String, Object> sobre = evento.getPayload();
        assertThat(sobre).containsEntry("tipoEvento", "PedidoCreado")
                .containsEntry("pedidoId", pedido.id())
                .containsEntry("version", 1L);
        assertThat((Map<String, Object>) sobre.get("data"))
                .containsEntry("clienteId", pedido.clienteId())
                .containsEntry("estado", "CREADO");
    }

    @Test
    @SuppressWarnings("unchecked")
    void elCambioDeEstadoGuardaElPedidoYSuEventoConLaVersionNueva() {
        Pedido pedido = crear.crear(clave(), cliente(), Canal.APP, "t-0231", lineas(), T0);

        cambiar.cambiar(pedido.id(), EstadoPedido.PAGADO, 1L, T0.plusSeconds(30));

        PedidoDocument documento = mongo.findById(pedido.id(), PedidoDocument.class);
        assertThat(documento).isNotNull();
        assertThat(documento.getEstado()).isEqualTo(EstadoPedido.PAGADO);
        assertThat(documento.getVersion()).isEqualTo(2L);

        List<OutboxDocument> eventos = eventosDe(pedido.id());
        assertThat(eventos).extracting(OutboxDocument::getTipoEvento)
                .containsExactlyInAnyOrder("PedidoCreado", "EstadoCambiado");

        OutboxDocument cambio = eventos.stream()
                .filter(evento -> "EstadoCambiado".equals(evento.getTipoEvento()))
                .findFirst()
                .orElseThrow();
        assertThat(cambio.getAggregateVersion()).isEqualTo(2L);
        assertThat((Map<String, Object>) cambio.getPayload().get("data"))
                .containsEntry("estadoAnterior", "CREADO")
                .containsEntry("estadoNuevo", "PAGADO");
    }

    @Test
    void unCambioConVersionDesactualizadaNoEscribeEvento() {
        Pedido pedido = crear.crear(clave(), cliente(), Canal.APP, "t-0231", lineas(), T0);

        Pedido primeraLectura = pedidos.buscar(pedido.id()).orElseThrow();
        primeraLectura.pagar(T0.plusSeconds(5));
        pedidos.guardarCondicionado(primeraLectura, 1L);

        assertThatThrownBy(() -> cambiar.cambiar(pedido.id(), EstadoPedido.EN_PREPARACION, 1L,
                T0.plusSeconds(90)))
                .isInstanceOf(ConflictoVersionException.class);

        assertThat(eventosDe(pedido.id())).extracting(OutboxDocument::getTipoEvento)
                .as("el cambio rechazado no deja evento suelto")
                .containsExactly("PedidoCreado");
        assertThat(mongo.findById(pedido.id(), PedidoDocument.class).getEstado())
                .isEqualTo(EstadoPedido.PAGADO);
    }

    @Test
    void unAltaRechazadaPorColisionDeClaveNoDejaPedidoNiEventoNuevos() {
        String clave = clave();
        String cliente = cliente();

        Pedido original = crear.crear(clave, cliente, Canal.APP, "t-0231", lineas(), T0);

        assertThatThrownBy(() -> crear.crear(clave, cliente, Canal.APP, "t-0231",
                List.of(new LineaPedido("1800000000001", 1, Money.de(new BigDecimal("99.00")))), T0))
                .isInstanceOf(ConflictoIdempotenciaException.class);

        Query delCliente = new Query(Criteria.where("clienteId").is(cliente));
        assertThat(mongo.count(delCliente, PedidoDocument.class)).isEqualTo(1L);
        assertThat(eventosDe(original.id())).hasSize(1);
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
