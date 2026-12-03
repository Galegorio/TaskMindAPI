package com.taskmind.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskmind.api.support.IntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** O bean {@link Clock} é a única fonte de "agora": trocá-lo muda o tempo do serviço e dos controllers juntos. */
@IntegrationTest
class ApplicationClockTest {

    static final Instant FIXED = Instant.parse("2030-01-01T00:00:00Z");

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(FIXED, ZoneOffset.UTC);
        }
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void servicoEControllerDeRankingUsamOMesmoRelogio() throws Exception {
        mvc.perform(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":7001,\"title\":\"relógio\",\"priority\":3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.createdAt").value("2030-01-01T00:00:00Z"));
        mvc.perform(post("/api/prioritization/rank").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tasks\":[{\"id\":\"a\",\"priority\":3,\"createdAt\":\"2029-12-31T00:00:00Z\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.now").value("2030-01-01T00:00:00Z"));
    }
}
