package com.taskmind.api.web;

import static org.hamcrest.Matchers.containsString;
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
import org.springframework.test.web.servlet.ResultActions;

/**
 * Regras de contrato pela pilha HTTP: semântica do PATCH (ausente x nulo), números estritos, janela decimal, limite
 * dos ids do ranking e a invariante "tarefa concluída nunca tem pré-requisito em aberto".
 */
@IntegrationTest
class ContractRulesControllerTest {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    @Autowired
    private MockMvc mvc;

    private ResultActions createTask(int id, String extra) throws Exception {
        return mvc.perform(post("/api/tasks").contentType(JSON)
                .content("{\"id\":" + id + ",\"title\":\"Tarefa " + id + "\",\"priority\":3" + extra + "}"));
    }

    private ResultActions patchTask(int id, String json) throws Exception {
        return mvc.perform(patch("/api/tasks/" + id).contentType(JSON).content(json));
    }

    private ResultActions setStatus(int id, String status) throws Exception {
        return mvc.perform(patch("/api/tasks/" + id + "/status").contentType(JSON)
                .content("{\"status\":\"" + status + "\"}"));
    }

    private ResultActions addDependency(int id, int dependsOn) throws Exception {
        return mvc.perform(post("/api/tasks/" + id + "/dependencies").contentType(JSON)
                .content("{\"dependsOn\":" + dependsOn + "}"));
    }

    private ResultActions rank(String json) throws Exception {
        return mvc.perform(post("/api/prioritization/rank").contentType(JSON).content(json));
    }

    // ---------- PATCH: ausente x null ----------

    @Test
    void campoAusenteNaoMuda() throws Exception {
        createTask(1, ",\"description\":\"d\",\"dueAt\":\"2026-12-02T12:00:00Z\"");
        patchTask(1, "{\"priority\":5}").andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value(5))
                .andExpect(jsonPath("$.title").value("Tarefa 1"))
                .andExpect(jsonPath("$.description").value("d"))
                .andExpect(jsonPath("$.dueAt").value("2026-12-02T12:00:00Z"));
    }

    @Test
    void nullExplicitoApagaDescricaoEPrazo() throws Exception {
        createTask(1, ",\"description\":\"d\",\"dueAt\":\"2026-12-02T12:00:00Z\"");
        patchTask(1, "{\"description\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.description").doesNotExist())
                .andExpect(jsonPath("$.dueAt").value("2026-12-02T12:00:00Z"));
        patchTask(1, "{\"dueAt\":null}").andExpect(status().isOk())
                .andExpect(jsonPath("$.dueAt").doesNotExist());
    }

    @Test
    void nullExplicitoEmCampoObrigatorioDa422() throws Exception {
        createTask(1, "");
        patchTask(1, "{\"title\":null}").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ApiExceptionHandler.VALIDATION_FAILED))
                .andExpect(jsonPath("$.message").value("title: não pode ser removido (é obrigatório)"));
        patchTask(1, "{\"priority\":null}").andExpect(status().isUnprocessableEntity());
    }

    @Test
    void validacaoContinuaValendoDentroDoJsonNullable() throws Exception {
        createTask(1, "");
        patchTask(1, "{\"priority\":9}").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.messages[0]", containsString("priority")));
        patchTask(1, "{\"title\":\"\"}").andExpect(status().isUnprocessableEntity());
        patchTask(1, "{\"description\":\"" + "x".repeat(2001) + "\"}").andExpect(status().isUnprocessableEntity());
    }

    // ---------- números estritos ----------

    @Test
    void numeroQuebradoEmCampoInteiroEhRecusadoEmVezDeTruncado() throws Exception {
        mvc.perform(post("/api/tasks").contentType(JSON).content("{\"id\":1,\"title\":\"a\",\"priority\":3.7}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiExceptionHandler.MALFORMED_REQUEST))
                .andExpect(jsonPath("$.message", containsString("priority")));
    }

    // ---------- janela de urgência decimal (como no Logistics) ----------

    @Test
    void janelaDecimalNoCorpoMudaOResultado() throws Exception {
        // prazo em 12:00:40: fora de uma janela de 0.5 min (30 s), dentro de 0.75 min (45 s)
        String tasks = "\"tasks\":[{\"id\":\"normal\",\"priority\":5,\"createdAt\":\"2026-12-01T00:00:00Z\"},"
                + "{\"id\":\"prazo\",\"priority\":1,\"createdAt\":\"2026-12-01T00:00:00Z\","
                + "\"dueAt\":\"2026-12-02T12:00:40Z\"}]";
        String base = "{\"strategy\":\"CONTEXTUAL\",\"now\":\"2026-12-02T12:00:00Z\",";
        rank(base + "\"urgentWindowMinutes\":0.5," + tasks + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.ranked[0]").value("normal"));
        rank(base + "\"urgentWindowMinutes\":0.75," + tasks + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.ranked[0]").value("prazo"));
    }

    @Test
    void janelaDecimalNaQueryEJanelaInvalida() throws Exception {
        mvc.perform(get("/api/tasks/urgent")
                .param("urgentWindowMinutes", "0.5")).andExpect(status().isOk());
        mvc.perform(get("/api/tasks/urgent")
                .param("urgentWindowMinutes", "-1")).andExpect(status().isUnprocessableEntity());
        rank("{\"urgentWindowMinutes\":-0.5,\"tasks\":[]}").andExpect(status().isUnprocessableEntity());
        rank("{\"urgentWindowMinutes\":1E+999999999,\"tasks\":[]}").andExpect(status().isUnprocessableEntity());
    }

    // ---------- limite do id no ranking ----------

    @Test
    void idDoRankingTemTamanhoMaximo() throws Exception {
        String ok = "a".repeat(RankItem.MAX_ID_LENGTH);
        rank("{\"tasks\":[{\"id\":\"" + ok + "\",\"priority\":3,\"createdAt\":\"2026-12-01T00:00:00Z\"}]}")
                .andExpect(status().isOk());
        rank("{\"tasks\":[{\"id\":\"" + ok + "a\",\"priority\":3,\"createdAt\":\"2026-12-01T00:00:00Z\"}]}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.messages[0]", containsString("tasks[0].id")));
    }

    // ---------- invariante de conclusão ----------

    @Test
    void tarefaEncerradaNaoGanhaDependencia() throws Exception {
        createTask(1, "");
        createTask(2, "");
        setStatus(1, "COMPLETED").andExpect(status().isOk());
        addDependency(1, 2).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_DEPENDENCY"))
                .andExpect(jsonPath("$.reason").value("CLOSED_TASK"))
                .andExpect(jsonPath("$.taskId").value(1))
                .andExpect(jsonPath("$.dependencyId").value(2))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void reabrirComDependenteConcluidaDa409ComAsDependentes() throws Exception {
        createTask(1, "");
        createTask(2, "");
        addDependency(2, 1).andExpect(status().isCreated());
        setStatus(1, "COMPLETED");
        setStatus(2, "COMPLETED");
        setStatus(1, "PENDING").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TASK_TRANSITION"))
                .andExpect(jsonPath("$.reason").value("COMPLETED_DEPENDENTS"))
                .andExpect(jsonPath("$.dependents[0]").value(2));
    }

    // ---------- instantes e textos vazios ----------

    @Test
    void instanteQueNaoEhTextoIsoDa400ENaoMudaOPrazo() throws Exception {
        createTask(1, ",\"dueAt\":\"2026-12-02T12:00:00Z\"");
        for (String value : new String[] {"5", "1.5", "1e400", "\"1893456000\"", "\"\"", "\" \""}) {
            patchTask(1, "{\"dueAt\":" + value + "}").andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(ApiExceptionHandler.MALFORMED_REQUEST))
                    .andExpect(jsonPath("$.message").value(containsString("dueAt: valor inválido")));
            createTask(2, ",\"dueAt\":" + value).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/tasks/1")).andExpect(jsonPath("$.dueAt").value("2026-12-02T12:00:00Z"));
        patchTask(1, "{\"dueAt\":\"2026-12-02T12:00:00-03:00\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.dueAt").value("2026-12-02T15:00:00Z"));
    }

    @Test
    void prioridadeVaziaNoPatchDa422EmVezDeSerIgnorada() throws Exception {
        createTask(1, "");
        patchTask(1, "{\"priority\":\"\"}").andExpect(status().isUnprocessableEntity());
    }
}
