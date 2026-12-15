package com.taskmind.api.config;

import java.time.Instant;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.module.SimpleModule;

/** Módulos extras do Jackson. O Spring Boot registra no {@code JsonMapper} todo bean do tipo {@link JacksonModule}. */
@Configuration(proxyBeanMethods = false)
public class JacksonConfig {

    /**
     * Permite {@code JsonNullable} nos DTOs de PATCH: campo ausente, {@code null} explícito e valor são distintos.
     * Texto vazio num campo numérico conta como nulo (recusado); o padrão do módulo o trataria como ausente.
     */
    @Bean
    JacksonModule jsonNullableModule() {
        return new JsonNullableJackson3Module().mapBlankStringToNull(true);
    }

    @Bean
    JacksonModule isoInstantModule() {
        return new SimpleModule("iso-instant").addDeserializer(Instant.class, new IsoInstantDeserializer());
    }
}
