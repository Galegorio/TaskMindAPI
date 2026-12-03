package com.taskmind.api.config;

import com.fasterxml.jackson.databind.Module;
import org.openapitools.jackson.nullable.JsonNullableModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Módulos extras do Jackson. O Spring Boot registra no {@code ObjectMapper} todo bean do tipo {@link Module}. */
@Configuration(proxyBeanMethods = false)
public class JacksonConfig {

    /** Permite {@code JsonNullable} nos DTOs de PATCH: campo ausente, {@code null} explícito e valor são distintos. */
    @Bean
    Module jsonNullableModule() {
        return new JsonNullableModule();
    }
}
