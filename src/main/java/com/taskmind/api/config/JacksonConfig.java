package com.taskmind.api.config;

import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JacksonModule;

/** Módulos extras do Jackson. O Spring Boot registra no {@code JsonMapper} todo bean do tipo {@link JacksonModule}. */
@Configuration(proxyBeanMethods = false)
public class JacksonConfig {

    /** Permite {@code JsonNullable} nos DTOs de PATCH: campo ausente, {@code null} explícito e valor são distintos. */
    @Bean
    JacksonModule jsonNullableModule() {
        return new JsonNullableJackson3Module();
    }
}
