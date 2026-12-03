package com.taskmind.api;

import com.taskmind.api.support.TestcontainersConfiguration;
import org.springframework.boot.SpringApplication;

/**
 * Sobe a API em desenvolvimento com o PostgreSQL num container, sem instalar nem configurar banco:
 * {@code ./mvnw spring-boot:test-run}. Precisa só do Docker. Os dados somem quando a aplicação para.
 */
public final class TestTaskMindApiApplication {

    private TestTaskMindApiApplication() {
    }

    public static void main(String[] args) {
        SpringApplication.from(TaskMindApiApplication::main).with(TestcontainersConfiguration.class).run(args);
    }
}
