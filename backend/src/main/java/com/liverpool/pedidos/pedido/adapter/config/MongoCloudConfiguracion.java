package com.liverpool.pedidos.pedido.adapter.config;

import org.springframework.boot.autoconfigure.mongo.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.util.concurrent.TimeUnit;

/**
 * El arranque en cloud es el tramo más lento del cableado: mientras se crean los
 * índices, la salida Direct VPC egress y el NAT de Cloud Run todavía están
 * abriendo el paso hacia Atlas. Con el timeout de selección por defecto (30 s) el
 * driver se rinde antes de que ese hueco cierre y el contexto falla; el startup
 * probe concede unos 250 s, así que aquí se amplía la espera a ese margen.
 */
@Configuration
@Profile("cloud")
public class MongoCloudConfiguracion {

    @Bean
    MongoClientSettingsBuilderCustomizer tiemposDeEsperaEnCloud() {
        return builder -> builder
                .applyToClusterSettings(cluster -> cluster
                        .serverSelectionTimeout(120, TimeUnit.SECONDS))
                .applyToSocketSettings(socket -> socket
                        .connectTimeout(60, TimeUnit.SECONDS));
    }
}
