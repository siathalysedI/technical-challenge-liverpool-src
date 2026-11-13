package com.liverpool.pedidos.pedido.adapter.config;

import com.mongodb.MongoClientSettings;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class MongoCloudConfiguracionTest {

    @Test
    void ampliaLosTiemposDeEsperaDelCliente() {
        MongoClientSettings.Builder builder = MongoClientSettings.builder();

        new MongoCloudConfiguracion().tiemposDeEsperaEnCloud().customize(builder);
        MongoClientSettings settings = builder.build();

        assertThat(settings.getClusterSettings().getServerSelectionTimeout(TimeUnit.SECONDS))
                .isEqualTo(120);
        assertThat(settings.getSocketSettings().getConnectTimeout(TimeUnit.SECONDS))
                .isEqualTo(60);
    }

    @Test
    void soloAplicaEnElPerfilCloud() {
        assertThat(MongoCloudConfiguracion.class.getAnnotation(Profile.class).value())
                .containsExactly("cloud");
    }
}
