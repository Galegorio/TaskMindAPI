package com.taskmind.api.web;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskmind.api.support.IntegrationTest;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.CannotCreateTransactionException;

/** Paginação e filtros da listagem, ETag/If-Match e histórico, pela pilha HTTP completa. */
@IntegrationTest
class TaskListingAndVersionTest {

    @Autowired
    private MockMvc mvc;

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String create(int id, int priority) throws Exception {
        return send(post("/api/tasks"), "{\"id\":" + id + ",\"title\":\"t\",\"priority\":" + priority + "}")
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("ETag");
    }

    @Test
    void semParametrosDevolveTudoEComParametrosUmaPagina() throws Exception {
        for (int id = 1; id <= 60; id++) {
            create(id, id % 2 + 1);
        }
        mvc.perform(get("/api/tasks")).andExpect(jsonPath("$", hasSize(60)))
                .andExpect(header().string("X-Total-Count", "60"));
        mvc.perform(get("/api/tasks?page=1")).andExpect(jsonPath("$", hasSize(10)))
                .andExpect(header().string("X-Total-Count", "60"));
        mvc.perform(get("/api/tasks?priority=2&size=2&page=1")).andExpect(jsonPath("$[*].id", contains(5, 7)))
                .andExpect(header().string("X-Total-Count", "30"));
        mvc.perform(get("/api/tasks?status=COMPLETED")).andExpect(jsonPath("$", hasSize(0)));
        for (String ruim : new String[] {"size=0", "size=501", "page=-1", "page=2147483647", "status=BLOCKED",
            "dueBefore=-5000-01-01T00:00:00Z", "dueBefore=%2B1000000000-12-31T23:59:59Z"}) {
            mvc.perform(get(URI.create("/api/tasks?" + ruim))).andExpect(status().isUnprocessableEntity());
        }
    }

    @Test
    void erroSaiEmJsonMesmoQueOClientePecaOutroFormato() throws Exception {
        create(1, 3);
        mvc.perform(get("/api/tasks/99").accept(MediaType.TEXT_XML)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
        mvc.perform(get("/api/tasks/abc").accept(MediaType.TEXT_XML)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mvc.perform(get("/api/tasks/1").accept(MediaType.TEXT_XML)).andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.code").value("NOT_ACCEPTABLE"));
    }

    @Test
    void semBancoResponde503() {
        var resposta = new ApiExceptionHandler()
                .databaseUnavailable(new CannotCreateTransactionException("sem conexão"));
        assertEquals(503, resposta.getStatusCode().value());
        assertEquals("DATABASE_UNAVAILABLE", resposta.getBody().get("code"));
    }

    @Test
    void ifMatchImpedeSobrescreverEdicaoAlheia() throws Exception {
        String lido = create(1, 3);
        mvc.perform(get("/api/tasks/1")).andExpect(header().string("ETag", lido));
        String novo = send(patch("/api/tasks/1").header("If-Match", lido), "{\"priority\":5}")
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag");
        assertNotEquals(lido, novo);
        send(patch("/api/tasks/1").header("If-Match", lido), "{\"priority\":1}")
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("TASK_CHANGED"));
        send(patch("/api/tasks/1/status").header("If-Match", lido), "{\"status\":\"COMPLETED\"}")
                .andExpect(status().isPreconditionFailed());
        mvc.perform(delete("/api/tasks/1").header("If-Match", lido)).andExpect(status().isPreconditionFailed());
        send(patch("/api/tasks/1/status").header("If-Match", "*"), "{\"status\":\"IN_PROGRESS\"}")
                .andExpect(status().isOk());
        String atual = mvc.perform(get("/api/tasks/1")).andReturn().getResponse().getHeader("ETag");
        mvc.perform(delete("/api/tasks/1").header("If-Match", lido + ", " + atual)).andExpect(status().isNoContent());
    }

    @Test
    void historicoRegistraCadaMudancaESobreviveAExclusao() throws Exception {
        create(1, 3);
        create(2, 3);
        send(patch("/api/tasks/1"), "{\"title\":\"segredo\",\"priority\":5}");
        send(patch("/api/tasks/1"), "{\"priority\":5}"); // nada mudou: não entra
        send(post("/api/tasks/1/dependencies"), "{\"dependsOn\":2}");
        mvc.perform(delete("/api/tasks/1/dependencies/2"));
        send(patch("/api/tasks/1/status"), "{\"status\":\"COMPLETED\"}");
        mvc.perform(delete("/api/tasks/1")).andExpect(status().isNoContent());
        String corpo = mvc.perform(get("/api/tasks/1/history")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", contains("CREATED", "CHANGED", "CHANGED", "CHANGED", "CHANGED",
                        "CHANGED", "DELETED")))
                .andExpect(jsonPath("$[1:6].field", contains("title", "priority", "dependsOn", "dependsOn", "status")))
                .andExpect(jsonPath("$[5].oldValue").value("PENDING"))
                .andExpect(jsonPath("$[5].newValue").value("COMPLETED"))
                .andReturn().getResponse().getContentAsString();
        assertEquals(-1, corpo.indexOf("segredo"));
        mvc.perform(get("/api/tasks/99/history")).andExpect(status().isNotFound());
    }
}
