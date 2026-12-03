package com.taskmind.api;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** Ponto de entrada da API de tarefas do TaskMind. */
@SpringBootApplication
public class TaskMindApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(TaskMindApiApplication.class, args);
    }

    /**
     * Fonte única de "agora" da aplicação, em UTC. Serviço e controllers recebem este relógio em vez de chamar
     * {@code Instant.now()}; um teste pode trocá-lo por um relógio fixo (bean {@code @Primary}).
     */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
