package com.taskmind.api.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskmind.api.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

/** Estados, dependências e ranking pela pilha HTTP completa (roteamento, JSON, validação e erros). */
@IntegrationTest
class TaskLifecycleControllerTest {

    @Autowired
    private MockMvc mvc;

    private ResultActions postTask(int id, int priority) throws Exception {
        return mvc.perform(post("/api/tasks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":" + id + ",\"title\":\"Tarefa " + id + "\",\"priority\":" + priority + "}"));
    }

    private ResultActions setStatus(int id, String status) throws Exception {
        return mvc.perform(patch("/api/tasks/" + id + "/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\"}"));
    }

    private ResultActions addDependency(int id, int dependsOn) throws Exception {
        return mvc.perform(post("/api/tasks/" + id + "/dependencies").contentType(MediaType.APPLICATION_JSON)
                .content("{\"dependsOn\":" + dependsOn + "}"));
    }

    private ResultActions rank(String json) throws Exception {
        return mvc.perform(post("/api/prioritization/rank").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    // ---------- tarefas e estados ----------

    @Test
    void respostaDaTarefaTemStatusAlemDeCompleted() throws Exception {
        postTask(1, 3).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.completed").value(false));
    }

    @Test
    void consultaPorIdEDevolve404QuandoNaoExiste() throws Exception {
        postTask(1, 3);
        mvc.perform(get("/api/tasks/1")).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(1));
        mvc.perform(get("/api/tasks/99")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"))
                .andExpect(jsonPath("$.taskId").value(99));
        mvc.perform(get("/api/tasks/abc")).andExpect(status().isBadRequest());
    }

    @Test
    void tasksPendingContinuaSendoUmaRotaPropriaEnaoUmId() throws Exception {
        postTask(1, 3);
        mvc.perform(get("/api/tasks/pending")).andExpect(status().isOk()).andExpect(jsonPath("$[0]").value(1));
    }

    @Test
    void mudaEstadoEConcluidaAtualizaCompleted() throws Exception {
        postTask(1, 3);
        setStatus(1, "IN_PROGRESS").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        setStatus(1, "COMPLETED").andExpect(status().isOk())
                .andExpect(jsonPath("$.completed").value(true));
    }

    @Test
    void transicaoInvalidaDevolve409ComCodigo() throws Exception {
        postTask(1, 3);
        setStatus(1, "COMPLETED");
        setStatus(1, "IN_PROGRESS").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TASK_TRANSITION"))
                .andExpect(jsonPath("$.from").value("COMPLETED"))
                .andExpect(jsonPath("$.to").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.reason").value("NOT_ALLOWED"))
                .andExpect(jsonPath("$.allowed[0]").value("PENDING"));
        setStatus(1, "BLOCKED").andExpect(status().isConflict());
    }

    @Test
    void estadoDesconhecidoOuAusenteNaoEAceito() throws Exception {
        postTask(1, 3);
        setStatus(1, "FOO").andExpect(status().isBadRequest());
        mvc.perform(patch("/api/tasks/1/status").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnprocessableEntity());
        setStatus(99, "COMPLETED").andExpect(status().isNotFound());
    }

    // ---------- dependências ----------

    @Test
    void dependenciaBloqueiaELiberaAoConcluir() throws Exception {
        postTask(1, 1);
        postTask(2, 5);
        addDependency(2, 1).andExpect(status().isCreated())
                .andExpect(jsonPath("$.blocked").value(true))
                .andExpect(jsonPath("$.dependsOn[0]").value(1))
                .andExpect(jsonPath("$.pending[0]").value(1));
        mvc.perform(get("/api/tasks/pending")).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0]").value(1));
        setStatus(2, "IN_PROGRESS").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TASK_TRANSITION"));

        setStatus(1, "COMPLETED").andExpect(status().isOk());
        mvc.perform(get("/api/tasks/2/dependencies")).andExpect(status().isOk())
                .andExpect(jsonPath("$.blocked").value(false));
        mvc.perform(get("/api/tasks/pending")).andExpect(jsonPath("$[0]").value(2));
    }

    @Test
    void cicloDevolve409ComOCaminho() throws Exception {
        postTask(1, 1);
        postTask(2, 1);
        addDependency(2, 1).andExpect(status().isCreated());
        addDependency(1, 2).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CIRCULAR_DEPENDENCY"))
                .andExpect(jsonPath("$.cycle.length()").value(3));
    }

    @Test
    void dependenciaInvalidaDevolve422() throws Exception {
        postTask(1, 1);
        addDependency(1, 1).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_DEPENDENCY"))
                .andExpect(jsonPath("$.reason").value("SELF_DEPENDENCY"))
                .andExpect(jsonPath("$.taskId").value(1));
        addDependency(1, 99).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("UNKNOWN_DEPENDENCY"))
                .andExpect(jsonPath("$.taskId").value(1))
                .andExpect(jsonPath("$.dependencyId").value(99));
        addDependency(99, 1).andExpect(status().isNotFound());
        mvc.perform(post("/api/tasks/1/dependencies").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void removerDependenciaDevolve204ESegundaVezDevolve404() throws Exception {
        postTask(1, 1);
        postTask(2, 5);
        addDependency(2, 1);
        mvc.perform(delete("/api/tasks/2/dependencies/1")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/tasks/2/dependencies/1")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_NOT_FOUND"));
    }

    // ---------- ranking sem persistência ----------

    @Test
    void rankContextualColocaUrgentePrimeiro() throws Exception {
        rank("{\"now\":\"2026-12-02T12:00:00Z\",\"tasks\":["
                + "{\"id\":\"calma\",\"priority\":5,\"createdAt\":\"2026-12-01T00:00:00Z\","
                + "\"dueAt\":\"2026-12-02T20:00:00Z\"},"
                + "{\"id\":\"urgente\",\"priority\":1,\"createdAt\":\"2026-12-01T00:00:00Z\","
                + "\"dueAt\":\"2026-12-02T12:10:00Z\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.strategy").value("CONTEXTUAL"))
                .andExpect(jsonPath("$.ranked[0]").value("urgente"))
                .andExpect(jsonPath("$.ranked[1]").value("calma"));
    }

    @Test
    void rankNaoGravaNada() throws Exception {
        rank("{\"strategy\":\"BASIC\",\"tasks\":"
                + "[{\"id\":\"a\",\"priority\":3,\"createdAt\":\"2026-12-01T00:00:00Z\"}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.ranked[0]").value("a"));
        mvc.perform(get("/api/tasks")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void rankValidaEntrada() throws Exception {
        rank("{\"tasks\":[{\"id\":\"a\",\"priority\":9,\"createdAt\":\"2026-12-01T00:00:00Z\"}]}")
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.error").value("ValidationError"));
        rank("{\"tasks\":[{\"id\":\"a\",\"priority\":3}]}").andExpect(status().isUnprocessableEntity());
        rank("{}").andExpect(status().isUnprocessableEntity());
        rank("{\"strategy\":\"FOO\",\"tasks\":[]}").andExpect(status().isBadRequest());
        rank("{\"tasks\":[{\"id\":\"a\",\"priority\":3,\"createdAt\":\"2026-12-01T00:00:00Z\"},"
                + "{\"id\":\"a\",\"priority\":2,\"createdAt\":\"2026-12-01T00:00:00Z\"}]}")
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void excluirTarefaComDependentesDevolve409ComQuemDepende() throws Exception {
        postTask(1, 3);
        postTask(2, 3);
        postTask(3, 3);
        addDependency(2, 1);
        addDependency(3, 1);
        mvc.perform(delete("/api/tasks/1")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TASK_HAS_DEPENDENTS"))
                .andExpect(jsonPath("$.taskId").value(1))
                .andExpect(jsonPath("$.dependents.length()").value(2))
                .andExpect(jsonPath("$.dependents[0]").value(2))
                .andExpect(jsonPath("$.dependents[1]").value(3));
    }

    /** Toda rota que recebe {@code {id}} responde 404 com o mesmo corpo quando a tarefa não existe. */
    @Test
    void todaRotaComIdDevolve404PadronizadoParaTarefaInexistente() throws Exception {
        postTask(1, 3);
        String json = MediaType.APPLICATION_JSON_VALUE;
        RequestBuilder[] rotas = {
            get("/api/tasks/99"),
            patch("/api/tasks/99").contentType(json).content("{\"priority\":2}"),
            delete("/api/tasks/99"),
            patch("/api/tasks/99/status").contentType(json).content("{\"status\":\"COMPLETED\"}"),
            get("/api/tasks/99/dependencies"),
            post("/api/tasks/99/dependencies").contentType(json).content("{\"dependsOn\":1}"),
            delete("/api/tasks/99/dependencies/1"),
        };
        for (RequestBuilder rota : rotas) {
            mvc.perform(rota).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"))
                    .andExpect(jsonPath("$.taskId").value(99))
                    .andExpect(jsonPath("$.message").value("tarefa 99 não encontrada"));
        }
    }

    /** Janela enorme não pode virar 500: ou é recusada (422) ou trata tudo com prazo como urgente. */
    @Test
    void janelaDeUrgenciaEnormeNaoDerrubaAApi() throws Exception {
        String rankBody = "{\"strategy\":\"CONTEXTUAL\",\"now\":\"2026-12-02T12:00:00Z\",\"urgentWindowMinutes\":%d,"
                + "\"tasks\":[{\"id\":\"semPrazo\",\"priority\":5,\"createdAt\":\"2026-12-01T00:00:00Z\"},"
                + "{\"id\":\"distante\",\"priority\":1,\"createdAt\":\"2026-12-01T00:00:00Z\","
                + "\"dueAt\":\"2999-01-01T00:00:00Z\"}]}";
        // estoura Duration.ofMinutes
        rank(String.format(rankBody, Long.MAX_VALUE)).andExpect(status().isUnprocessableEntity());
        // cabe em Duration, mas now + janela passa de Instant.MAX: tudo com prazo é urgente,
        // então a de prioridade 1 com prazo em 2999 passa na frente da de prioridade 5 sem prazo
        rank(String.format(rankBody, 1_000_000_000_000_000L)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ranked[0]").value("distante"))
                .andExpect(jsonPath("$.ranked[1]").value("semPrazo"));

        postTask(1, 3);
        mvc.perform(get("/api/tasks/urgent").param("urgentWindowMinutes", String.valueOf(Long.MAX_VALUE)))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/tasks/pending").param("strategy", "CONTEXTUAL")
                .param("urgentWindowMinutes", "1000000000000000")).andExpect(status().isOk());
    }

    @Test
    void rankComElementoNuloNaListaDevolve422ENao500() throws Exception {
        rank("{\"tasks\":[null]}").andExpect(status().isUnprocessableEntity());
        rank("{\"tasks\":[{\"id\":\"a\",\"priority\":3,\"createdAt\":\"2026-12-01T00:00:00Z\"},null]}")
                .andExpect(status().isUnprocessableEntity());
    }
}
