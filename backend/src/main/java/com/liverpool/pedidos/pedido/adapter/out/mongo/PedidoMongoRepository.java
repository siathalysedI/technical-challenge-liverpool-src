package com.liverpool.pedidos.pedido.adapter.out.mongo;

import com.liverpool.pedidos.pedido.application.ConflictoVersionException;
import com.liverpool.pedidos.pedido.application.CriteriosBusqueda;
import com.liverpool.pedidos.pedido.application.Pagina;
import com.liverpool.pedidos.pedido.application.PedidoRepository;
import com.liverpool.pedidos.pedido.application.ResultadoBusqueda;
import com.liverpool.pedidos.pedido.domain.Pedido;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Adaptador Mongo del puerto de persistencia. La escritura condicionada es la del
 * modelo de datos (docs/architecture/08--MODELO-MONGO.md): filtrar por la versión
 * leída y actualizar; matched=0 sin upsert significa que otro avanzó la versión
 * primero (409 en REST). El alta es un upsert de documento único filtrando
 * version=0: sin transacciones multi-documento en M0, la unicidad de _id hace el
 * trabajo —si el pedido ya existía, el insert choca por llave duplicada y se lee
 * como conflicto de versión.
 */
@Repository
public class PedidoMongoRepository implements PedidoRepository {

    private final MongoTemplate mongo;

    public PedidoMongoRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Optional<Pedido> buscar(String id) {
        return Optional.ofNullable(mongo.findById(id, PedidoDocument.class)).map(PedidoDocument::aDominio);
    }

    @Override
    public ResultadoBusqueda buscar(CriteriosBusqueda criterios, Pagina pagina) {
        Query consulta = new Query(filtro(criterios))
                .with(Sort.by(Sort.Direction.DESC, "creadoEn"))
                .skip((long) pagina.indice() * pagina.tamano())
                .limit(pagina.tamano());
        List<Pedido> contenido = mongo.find(consulta, PedidoDocument.class).stream()
                .map(PedidoDocument::aDominio)
                .toList();
        long total = mongo.count(new Query(filtro(criterios)), PedidoDocument.class);
        return new ResultadoBusqueda(contenido, pagina, total);
    }

    @Override
    public void guardarCondicionado(Pedido pedido, long versionEsperada) {
        Query condicion = new Query(Criteria.where("_id").is(pedido.id())
                .and("version").is(versionEsperada));
        Update cambio = new Update()
                .set("clienteId", pedido.clienteId())
                .set("canal", pedido.canal())
                .set("estado", pedido.estado())
                .set("tiendaId", pedido.tiendaId())
                .set("lineas", pedido.lineas().stream()
                        .map(linea -> new PedidoDocument.LineaDocumento(
                                linea.sku(), linea.cantidad(), linea.precio().importe()))
                        .toList())
                .set("total", pedido.total().importe())
                .set("version", pedido.version())
                .set("creadoEn", pedido.creadoEn())
                .set("actualizadoEn", pedido.actualizadoEn());
        try {
            var resultado = mongo.upsert(condicion, cambio, PedidoDocument.class);
            if (resultado.getMatchedCount() == 0 && resultado.getUpsertedId() == null) {
                throw conflicto(pedido.id(), versionEsperada);
            }
        } catch (DuplicateKeyException e) {
            throw conflicto(pedido.id(), versionEsperada);
        }
    }

    private ConflictoVersionException conflicto(String pedidoId, long versionEsperada) {
        long versionActual = Optional.ofNullable(mongo.findById(pedidoId, PedidoDocument.class))
                .map(PedidoDocument::getVersion)
                .orElse(0L);
        return new ConflictoVersionException(pedidoId, versionEsperada, versionActual);
    }

    /**
     * El eje es clienteId + creadoEn, que es el prefijo del índice idx_cliente_fecha;
     * estado se añade cuando el caso de operación lo pide. Rango inclusivo por contrato.
     */
    private Criteria filtro(CriteriosBusqueda criterios) {
        Criteria principal = Criteria.where("clienteId").is(criterios.clienteId());
        if (criterios.estado() != null) {
            principal = principal.and("estado").is(criterios.estado());
        }
        if (criterios.fechaDesde() != null && criterios.fechaHasta() != null) {
            return principal.and("creadoEn").gte(criterios.fechaDesde()).lte(criterios.fechaHasta());
        }
        if (criterios.fechaDesde() != null) {
            return principal.and("creadoEn").gte(criterios.fechaDesde());
        }
        if (criterios.fechaHasta() != null) {
            return principal.and("creadoEn").lte(criterios.fechaHasta());
        }
        return principal;
    }
}
