package com.taskmind.api.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.taskmind.api.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Contrato dos erros pela pilha HTTP completa: todo erro, de qualquer origem (Jackson, conversão de parâmetros,
 * Bean Validation, roteamento do Spring), sai com {@code error}, {@code code} e {@code message}.
 */
@IntegrationTest
class ErrorResponseContractTest {

    @Autowired
    private MockMvc mvc;

    private ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static void entradaMalformada(ResultActions r, String mensagem) throws Exception {
        r.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("ValidationError"))
                .andExpect(jsonPath("$.code").value(ApiExceptionHandler.MALFORMED_REQUEST))
                .andExpect(jsonPath("$.message").value(mensagem))
                .andExpect(jsonPath("$.messages[0]").value(mensagem));
    }

    // ---------- 400: entrada que nem chega a ser interpretada ----------

    @Test
    void jsonMalformadoDevolve400NoFormatoDaApi() throws Exception {
        entradaMalformada(postJson("/api/tasks", "{\"id\": 1,"), "JSON malformado");
    }

    @Test
    void corpoAusenteDevolve400() throws Exception {
        entradaMalformada(postJson("/api/tasks", ""), "corpo da requisição ausente ou ilegível");
    }

    @Test
    void numeroComTextoDizOCampoEOValor() throws Exception {
        entradaMalformada(postJson("/api/tasks", "{\"id\":1,\"title\":\"a\",\"priority\":\"abc\"}"),
                "priority: valor inválido 'abc'");
    }

    @Test
    void estruturaErradaDizOCampo() throws Exception {
        entradaMalformada(postJson("/api/tasks", "{\"id\":1,\"title\":\"a\",\"priority\":[3]}"),
                "priority: tipo inválido");
    }

    @Test
    void enumDesconhecidoDizOCampoEOValor() throws Exception {
        postJson("/api/tasks", "{\"id\":1,\"title\":\"a\",\"priority\":3}").andExpect(status().isCreated());
        entradaMalformada(mvc.perform(patch("/api/tasks/1/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"FOO\"}")), "status: valor inválido 'FOO'");
    }

    @Test
    void numeroNaoValeComoEstado() throws Exception {
        postJson("/api/tasks", "{\"id\":1,\"title\":\"a\",\"priority\":3}").andExpect(status().isCreated());
        for (String valor : new String[] {"3", "\"3\""}) {
            entradaMalformada(mvc.perform(patch("/api/tasks/1/status").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":" + valor + "}")), "status: valor inválido '3'");
        }
        mvc.perform(get("/api/tasks/1")).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void campoDesconhecidoERecusado() throws Exception {
        postJson("/api/tasks", "{\"id\":1,\"title\":\"a\",\"priority\":3}").andExpect(status().isCreated());
        entradaMalformada(mvc.perform(patch("/api/tasks/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"titel\":\"b\"}")), "campo desconhecido 'titel'");
        entradaMalformada(postJson("/api/prioritization/rank", "{\"tasks\":[{\"prioridade\":1}]}"),
                "campo desconhecido 'tasks[0].prioridade'");
    }

    @Test
    void campoAninhadoMostraOCaminhoCompleto() throws Exception {
        entradaMalformada(postJson("/api/prioritization/rank",
                "{\"tasks\":[{\"id\":\"a\",\"priority\":3,\"createdAt\":\"2026-12-01T00:00:00Z\",\"dueAt\":\"x\"}]}"),
                "tasks[0].dueAt: valor inválido 'x'");
    }

    @Test
    void nowMalformadoDa400TantoNoCorpoQuantoNaQuery() throws Exception {
        entradaMalformada(postJson("/api/prioritization/rank", "{\"now\":\"ontem\",\"tasks\":[]}"),
                "now: valor inválido 'ontem'");
        entradaMalformada(mvc.perform(get("/api/tasks/overdue").param("now", "ontem")), "now: valor inválido 'ontem'");
        entradaMalformada(mvc.perform(get("/api/tasks/pending").param("now", "2026-13-40")),
                "now: valor inválido '2026-13-40'");
    }

    @Test
    void nowEmBrancoNaQuerySignificaAgora() throws Exception {
        mvc.perform(get("/api/tasks/overdue").param("now", "  ")).andExpect(status().isOk());
        mvc.perform(get("/api/tasks/urgent").param("now", "2026-12-02T12:00:00Z")).andExpect(status().isOk());
    }

    @Test
    void idNaoNumericoNaRotaDevolve400() throws Exception {
        entradaMalformada(mvc.perform(get("/api/tasks/abc")), "id: valor inválido 'abc'");
    }

    @Test
    void valorEnormeNaoEEcoadoInteiro() throws Exception {
        String enorme = "x".repeat(5000);
        mvc.perform(get("/api/tasks/" + enorme))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("id: valor inválido '"
                        + "x".repeat(ApiExceptionHandler.MAX_ECHOED_VALUE) + "...'"));
    }

    // ---------- 422: bem formada, mas viola uma restrição ----------

    @Test
    void validacaoTemCodigoEMensagemResumida() throws Exception {
        postJson("/api/tasks", "{\"id\":1,\"title\":\"a\",\"priority\":9}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("ValidationError"))
                .andExpect(jsonPath("$.code").value(ApiExceptionHandler.VALIDATION_FAILED))
                .andExpect(jsonPath("$.message", containsString("priority: ")))
                .andExpect(jsonPath("$.messages[0]", containsString("priority: ")));
    }

    @Test
    void rankAceitaAteOLimiteERecusaAcima() throws Exception {
        postJson("/api/prioritization/rank", rankBody(RankRequest.MAX_TASKS)).andExpect(status().isOk());
        postJson("/api/prioritization/rank", rankBody(RankRequest.MAX_TASKS + 1))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ApiExceptionHandler.VALIDATION_FAILED))
                .andExpect(jsonPath("$.messages", hasItem(containsString("tasks: "))));
    }

    private static String rankBody(int n) {
        StringBuilder json = new StringBuilder("{\"strategy\":\"BASIC\",\"now\":\"2026-12-02T12:00:00Z\",\"tasks\":[");
        for (int i = 0; i < n; i++) {
            json.append(i == 0 ? "" : ",")
                    .append("{\"id\":\"t").append(i)
                    .append("\",\"priority\":3,\"createdAt\":\"2026-12-01T00:00:00Z\"}");
        }
        return json.append("]}").toString();
    }

    @Test
    void unicodeInvalidoERecusadoEmVezDeGravadoDiferente() throws Exception {
        for (String campos : new String[] {"\"title\":\"x\\ud800\"", "\"title\":\"x\",\"description\":\"\\udfff\""}) {
            postJson("/api/tasks", "{\"id\":1,\"priority\":3," + campos + "}")
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message", containsString("Unicode inválido")));
        }
        postJson("/api/tasks", "{\"id\":1,\"priority\":3,\"title\":\"\\ud83d\\ude00\"}")
                .andExpect(status().isCreated());
    }

    // ---------- erros do próprio Spring MVC ----------

    @Test
    void rotaInexistenteDevolve404NoFormatoDaApi() throws Exception {
        mvc.perform(get("/api/nao-existe"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NotFound"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").isString());
    }

    @Test
    void metodoNaoSuportadoDevolve405ComCabecalhoAllow() throws Exception {
        mvc.perform(put("/api/tasks"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.error").value("MethodNotAllowed"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void tipoDeConteudoNaoSuportadoDevolve415() throws Exception {
        mvc.perform(post("/api/tasks").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error").value("UnsupportedMediaType"))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }
}
