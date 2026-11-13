package com.liverpool.pedidos.pedido.adapter.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.liverpool.pedidos.pedido.adapter.in.rest.Problema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;

/**
 * El borde valida el JWT contra el emisor OIDC (firma, iss, aud, exp) sin llamada
 * síncrona al IdP por petición: las claves JWKS se cachean. Los scopes por
 * operación son los del contrato y de docs/architecture/09--SEGURIDAD-API.md:
 * pedidos:read para consultar, pedidos:write para crear y cambiar estado. /eventos
 * no lleva scope de negocio: el push de Pub/Sub entra con la identidad del
 * servicio autenticada por la plataforma (ingress de Cloud Run), no por el token
 * del cliente final.
 *
 * Si no hay emisor configurado —arranque local sin IdP— la cadena queda abierta y
 * se registra el hecho: en cloud la propiedad se fija con JWT_ISSUER_URI y esa
 * rama no existe.
 */
@Configuration
@EnableWebSecurity
public class SeguridadConfiguracion {

    private static final Logger log = LoggerFactory.getLogger(SeguridadConfiguracion.class);
    private static final MediaType PROBLEMA = MediaType.valueOf("application/problem+json");

    @Bean
    SecurityFilterChain cadenaFiltros(HttpSecurity http, ObjectProvider<JwtDecoder> decodificador,
                                      ObjectMapper json) throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        JwtDecoder jwt = decodificador.getIfAvailable();
        if (jwt == null) {
            log.warn("sin emisor OIDC configurado: el borde queda sin autenticación (solo válido en local)");
            return http.authorizeHttpRequests(registro -> registro.anyRequest().permitAll()).build();
        }

        http.oauth2ResourceServer(resourceServer -> resourceServer.jwt(jwtConfigurer ->
                jwtConfigurer.decoder(jwt)));
        http.authorizeHttpRequests(registro -> registro
                .requestMatchers("/eventos/**").permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers(HttpMethod.GET, "/pedidos", "/pedidos/*").hasAuthority("SCOPE_pedidos:read")
                .requestMatchers(HttpMethod.POST, "/pedidos").hasAuthority("SCOPE_pedidos:write")
                .requestMatchers(HttpMethod.PATCH, "/pedidos/*/estado").hasAuthority("SCOPE_pedidos:write")
                .anyRequest().authenticated());
        http.exceptionHandling(excepciones -> excepciones
                .authenticationEntryPoint((peticion, respuesta, e) ->
                        escribirProblema(respuesta, 401, "sin-credencial", json, peticion))
                .accessDeniedHandler((peticion, respuesta, e) ->
                        escribirProblema(respuesta, 403, "sin-permiso", json, peticion)));
        return http.build();
    }

    private void escribirProblema(HttpServletResponse respuesta, int estado, String tipo,
                                  ObjectMapper json, HttpServletRequest peticion) throws IOException {
        respuesta.setStatus(estado);
        respuesta.setContentType(PROBLEMA.toString());
        json.writeValue(respuesta.getWriter(),
                new Problema("https://api.liverpool-pedidos.example/errors/" + tipo,
                        estado == 401 ? "Falta el token o no es válido" : "El token no tiene el scope requerido",
                        estado, null, peticion.getRequestURI(), null));
    }
}
