package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.application.BuscarPedidosService;
import com.liverpool.pedidos.pedido.application.CriteriosBusqueda;
import com.liverpool.pedidos.pedido.application.ObtenerPedidoService;
import com.liverpool.pedidos.pedido.application.Pagina;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Lecturas del contrato: detalle por id y búsqueda paginada por cliente con
 * estado y rango de fechas opcionales. size tiene la cota del contrato (≤100) y
 * página desde cero; el sobre PaginaPedidosResponse es el del openapi.yaml.
 */
@RestController
@RequestMapping("/pedidos")
public class PedidoQueryController {

    private final ObtenerPedidoService obtener;
    private final BuscarPedidosService buscar;

    public PedidoQueryController(ObtenerPedidoService obtener, BuscarPedidosService buscar) {
        this.obtener = obtener;
        this.buscar = buscar;
    }

    @GetMapping("/{id}")
    public ResponseEntity<PedidoResponse> obtener(@PathVariable String id) {
        return ResponseEntity.ok(PedidoResponse.from(obtener.obtener(id)));
    }

    @GetMapping
    public ResponseEntity<PaginaPedidosResponse> buscar(
            @RequestParam String clienteId,
            @RequestParam(required = false) EstadoPedido estado,
            @RequestParam(required = false) Instant fechaDesde,
            @RequestParam(required = false) Instant fechaHasta,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        CriteriosBusqueda criterios = new CriteriosBusqueda(clienteId, estado, fechaDesde, fechaHasta);
        return ResponseEntity.ok(PaginaPedidosResponse.from(buscar.buscar(criterios, new Pagina(page, size))));
    }
}
