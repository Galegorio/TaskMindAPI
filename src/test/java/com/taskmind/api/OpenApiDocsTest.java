package com.taskmind.api;

import static org.hamcrest.Matchers.hasKey;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskmind.api.support.IntegrationTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** O documento OpenAPI descreve as rotas fora de produção e some no perfil {@code prod}. */
class OpenApiDocsTest {

    @Nested
    @IntegrationTest
    class ForaDeProducao {

        @Autowired
        private MockMvc mvc;

        @Test
        void documentoListaAsRotasEOsMetadados() throws Exception {
            mvc.perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.info.title").value("TaskMind API"))
                    .andExpect(jsonPath("$.info.version").isString())
                    .andExpect(jsonPath("$.paths", hasKey("/api/tasks")))
                    .andExpect(jsonPath("$.paths", hasKey("/api/tasks/{id}/dependencies")))
                    .andExpect(jsonPath("$.paths", hasKey("/api/prioritization/rank")));
        }
    }

    @Nested
    @IntegrationTest
    @ActiveProfiles("prod")
    class EmProducao {

        @Autowired
        private MockMvc mvc;

        @Test
        void documentoESwaggerFicamDesligados() throws Exception {
            mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
            mvc.perform(get("/swagger-ui.html")).andExpect(status().isNotFound());
        }
    }
}
