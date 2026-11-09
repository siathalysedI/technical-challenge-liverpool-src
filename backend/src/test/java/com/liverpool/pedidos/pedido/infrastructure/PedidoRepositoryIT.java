package com.liverpool.pedidos.pedido.infrastructure;

import com.liverpool.pedidos.pedido.adapter.out.mongo.PedidoDocument;
import com.liverpool.pedidos.pedido.application.ConflictoVersionException;
import com.liverpool.pedidos.pedido.application.CrearPedidoService;
import com.liverpool.pedidos.pedido.application.PedidoRepository;
import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import com.mongodb.ExplainVerbosity;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.mongodb.client.MongoClient;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistencia real del agregado contra un MongoDB de contenedor: lo que se
 * asevera es el documento guardado, no la respuesta de una llamada. Cubre las tres
 * piezas del modelo de docs/architecture/08--MODELO-MONGO.md que sostienen el
 * contrato: el alta en CREADO con versión 1, la escritura condicionada por versión
 * (409 sin tocar el documento) y la búsqueda resuelta por idx_cliente_fecha.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PedidoRepositoryIT {

    private static final Instant T0 = Instant.parse("2026-11-07T18:42:10Z");

    @Container
    @ServiceConnection
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    @Autowired
    private CrearPedidoService crear;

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

    @Test
    void elAltaDejaEnMongoElPedidoEnEstadoCreadoConVersionUno() {
        String cliente = cliente();
        Pedido pedido = crear.crear(clave(), cliente, Canal.APP, "t-0231", lineas(), T0);

        PedidoDocument documento = mongo.findById(pedido.id(), PedidoDocument.class);
        assertThat(documento).isNotNull();
        assertThat(documento.getEstado()).isEqualTo(EstadoPedido.CREADO);
        assertThat(documento.getVersion()).isEqualTo(1L);
        assertThat(documento.getTotal()).isEqualByComparingTo("2298.00");
        assertThat(documento.getClienteId()).isEqualTo(cliente);
        assertThat(documento.getLineas()).hasSize(2);
        assertThat(documento.getCreadoEn()).isEqualTo(T0);

        Pedido releido = pedidos.buscar(pedido.id()).orElseThrow();
        assertThat(releido.estado()).isEqualTo(EstadoPedido.CREADO);
        assertThat(releido.version()).isEqualTo(1L);
        assertThat(releido.total().centavos()).isEqualTo(229800L);
        assertThat(releido.lineas()).containsExactlyElementsOf(pedido.lineas());
    }

    @Test
    void unaVersionDesactualizadaSeRechazaYNoTocaElDocumento() {
        Pedido pedido = crear.crear(clave(), cliente(), Canal.APP, "t-0231", lineas(), T0);

        Pedido primeraLectura = pedidos.buscar(pedido.id()).orElseThrow();
        primeraLectura.pagar(T0.plusSeconds(5));
        pedidos.guardarCondicionado(primeraLectura, 1L);

        Pedido versionVigente = pedidos.buscar(pedido.id()).orElseThrow();
        assertThat(versionVigente.estado()).isEqualTo(EstadoPedido.PAGADO);
        assertThat(versionVigente.version()).isEqualTo(2L);

        Pedido cambioConVersionVieja = pedidos.buscar(pedido.id()).orElseThrow();
        cambioConVersionVieja.preparar(T0.plusSeconds(10));
        assertThatThrownBy(() -> pedidos.guardarCondicionado(cambioConVersionVieja, 1L))
                .isInstanceOf(ConflictoVersionException.class)
                .hasMessageContaining("esperada 1")
                .hasMessageContaining("actual 2");

        Pedido sinTocar = pedidos.buscar(pedido.id()).orElseThrow();
        assertThat(sinTocar.estado()).isEqualTo(EstadoPedido.PAGADO);
        assertThat(sinTocar.version()).isEqualTo(2L);
        assertThat(sinTocar.actualizadoEn()).isEqualTo(T0.plusSeconds(5));
    }

    @Test
    void laMismaClaveDeIdempotenciaDevuelveElPedidoOriginalSinDuplicarlo() {
        String clave = clave();
        String cliente = cliente();

        Pedido primero = crear.crear(clave, cliente, Canal.APP, "t-0231", lineas(), T0);
        Pedido reenviado = crear.crear(clave, cliente, Canal.APP, "t-0231", lineas(), T0.plusSeconds(30));

        assertThat(reenviado.id()).isEqualTo(primero.id());
        assertThat(mongo.count(new Query(Criteria.where("clienteId").is(cliente)), PedidoDocument.class))
                .isEqualTo(1L);
        assertThat(mongo.getCollection("pedidos_idempotencia")
                .countDocuments(Filters.eq("_id", clave))).isEqualTo(1L);
        assertThat(mongo.getCollection("pedidos_outbox")
                .countDocuments(Filters.eq("pedidoId", primero.id()))).isEqualTo(1L);
    }

    @Test
    void laBusquedaPorClienteYRangoDeFechaSeResuelveConElIndiceCompuesto() {
        String cliente = cliente();
        crear.crear(clave(), cliente, Canal.APP, "t-0231", lineas(), T0);
        crear.crear(clave(), cliente, Canal.APP, "t-0231", lineas(), T0.plusSeconds(600));

        Document plan = mongo.getDb().getCollection("pedidos")
                .find(Filters.and(Filters.eq("clienteId", cliente),
                        Filters.gte("creadoEn", T0),
                        Filters.lte("creadoEn", T0.plusSeconds(3600))))
                .sort(Sorts.descending("creadoEn"))
                .explain(ExplainVerbosity.EXECUTION_STATS);

        String json = plan.toJson();
        assertThat(json).contains("IXSCAN");
        assertThat(json).contains("idx_cliente_fecha");
        assertThat(json).doesNotContain("COLLSCAN");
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
