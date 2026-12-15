package com.taskmind.api.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostgreSQL real, em container, para os testes de integração e para {@code ./mvnw spring-boot:test-run}. O
 * {@code @ServiceConnection} liga o datasource da aplicação a ele (sem URL nem senha na configuração).
 *
 * <p>Um container só para a JVM inteira: cada contexto Spring de teste recebe o mesmo, então o custo de subir o
 * banco é pago uma vez. A versão é a mesma do {@code docker-compose.yml}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    static final DockerImageName IMAGE = DockerImageName.parse("postgres:16-alpine");

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(IMAGE);

    /** O container compartilhado, já iniciado (para testes que montam a conexão por conta própria). */
    public static PostgreSQLContainer postgres() {
        POSTGRES.start();
        return POSTGRES;
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return POSTGRES;
    }
}
