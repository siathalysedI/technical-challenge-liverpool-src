package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Pedido;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Repository de prueba con la misma regla que el adaptador Mongo: la escritura se
 * condiciona a la versión vigente del guardado anterior. Aísla el caso de uso; en
 * integración el adaptador es real (docs/architecture/11--ESTRATEGIA-PRUEBAS.md).
 */
class PedidoRepositoryEnMemoria implements PedidoRepository {

    private record Guardado(Pedido pedido, long version) {
    }

    private final Map<String, Guardado> guardados = new HashMap<>();

    @Override
    public Optional<Pedido> buscar(String id) {
        return Optional.ofNullable(guardados.get(id)).map(Guardado::pedido);
    }

    @Override
    public ResultadoBusqueda buscar(CriteriosBusqueda criterios, Pagina pagina) {
        List<Pedido> coinciden = guardados.values().stream()
                .map(Guardado::pedido)
                .filter(pedido -> pedido.clienteId().equals(criterios.clienteId()))
                .filter(pedido -> criterios.estado() == null || pedido.estado() == criterios.estado())
                .filter(pedido -> criterios.fechaDesde() == null || !pedido.creadoEn().isBefore(criterios.fechaDesde()))
                .filter(pedido -> criterios.fechaHasta() == null || !pedido.creadoEn().isAfter(criterios.fechaHasta()))
                .sorted(Comparator.comparing(Pedido::creadoEn).reversed())
                .toList();
        int desde = pagina.indice() * pagina.tamano();
        List<Pedido> ventana = coinciden.stream().skip(desde).limit(pagina.tamano()).toList();
        return new ResultadoBusqueda(ventana, pagina, coinciden.size());
    }

    @Override
    public void guardarCondicionado(Pedido pedido, long versionEsperada) {
        Guardado actual = guardados.get(pedido.id());
        long vigente = actual == null ? 0L : actual.version();
        if (vigente != versionEsperada) {
            throw new ConflictoVersionException(pedido.id(), versionEsperada, vigente);
        }
        guardados.put(pedido.id(), new Guardado(pedido, pedido.version()));
    }

    int cantidadGuardados() {
        return guardados.size();
    }

    long versionGuardada(String id) {
        Guardado actual = guardados.get(id);
        return actual == null ? -1L : actual.version();
    }
}
