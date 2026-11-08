package com.liverpool.pedidos.pedido.adapter.config;

import com.liverpool.pedidos.pedido.application.BuscarPedidosService;
import com.liverpool.pedidos.pedido.application.CambiarEstadoService;
import com.liverpool.pedidos.pedido.application.ConsumoEstadoCambiadoService;
import com.liverpool.pedidos.pedido.application.CrearPedidoService;
import com.liverpool.pedidos.pedido.application.ObtenerPedidoService;
import com.liverpool.pedidos.pedido.application.PedidoRepository;
import com.liverpool.pedidos.pedido.application.PublicadorOutbox;
import com.liverpool.pedidos.pedido.application.RegistroEventosProcesados;
import com.liverpool.pedidos.pedido.application.RegistroIdempotencia;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cableado de los casos de uso: el núcleo se construye a mano con sus puertos, sin
 * anotaciones dentro del dominio (ADR-002). Los puertos los aportan los
 * adaptadores anotados; aquí solo se ensamblan.
 */
@Configuration
public class CasosDeUsoConfiguracion {

    @Bean
    CrearPedidoService crearPedidoService(PedidoRepository pedidos, RegistroIdempotencia idempotencia,
                                          PublicadorOutbox outbox) {
        return new CrearPedidoService(pedidos, idempotencia, outbox);
    }

    @Bean
    CambiarEstadoService cambiarEstadoService(PedidoRepository pedidos, PublicadorOutbox outbox) {
        return new CambiarEstadoService(pedidos, outbox);
    }

    @Bean
    ObtenerPedidoService obtenerPedidoService(PedidoRepository pedidos) {
        return new ObtenerPedidoService(pedidos);
    }

    @Bean
    BuscarPedidosService buscarPedidosService(PedidoRepository pedidos) {
        return new BuscarPedidosService(pedidos);
    }

    @Bean
    ConsumoEstadoCambiadoService consumoEstadoCambiadoService(RegistroEventosProcesados procesados) {
        return new ConsumoEstadoCambiadoService(procesados);
    }
}
