package com.liverpool.pedidos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Arranque del servicio de pedidos. El scheduling existe por el relay del outbox;
 * el dominio y los casos de uso se cablean en el adaptador, no aquí.
 */
@SpringBootApplication
@EnableScheduling
public class PedidosApplication {

    public static void main(String[] args) {
        SpringApplication.run(PedidosApplication.class, args);
    }
}
