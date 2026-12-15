package com.taskmind.api.web;

import static com.taskmind.api.web.V1OrganizationsTest.as;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.taskmind.api.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** {@code /api/v1}: tarefas dentro de uma organização, isolamento entre organizações e o contrato novo. */
@IntegrationTest
class V1TasksTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private String acme;
    private String base;

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor user, String json)
            throws Exception {
        return mvc.perform(request.with(user).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String createOrg(String owner, String slug) throws Exception {
        return JsonPath.read(send(post("/api/v1/organizations"), as(owner), "{\"slug\":\"" + slug
                + "\",\"name\":\"Org\"}").andReturn().getResponse().getContentAsString(), "$.id");
    }

    private void member(String subject, String role) throws Exception {
        send(put(base + "/members/" + subject), as("alice"), "{\"role\":\"" + role + "\"}")
                .andExpect(status().isCreated());
    }

    private MvcResult create(String json) throws Exception {
        return send(post(base + "/tasks"), as("alice"), json).andExpect(status().isCreated()).andReturn();
    }

    private String create(String title, int priority) throws Exception {
        return JsonPath.read(create("{\"title\":\"" + title + "\",\"priority\":" + priority + "}")
                .getResponse().getContentAsString(), "$.id");
    }

    private String etag(String task) throws Exception {
        return mvc.perform(get(base + "/tasks/" + task).with(as("alice"))).andExpect(status().isOk()).andReturn()
                .getResponse().getHeader("ETag");
    }

    @BeforeEach
    void organizacao() throws Exception {
        acme = createOrg("alice", "acme");
        base = "/api/v1/organizations/" + acme;
    }

    @Test
    void criaComUuidDoServidorEExternalIdDoCliente() throws Exception {
        MvcResult created = create("{\"externalId\":\"ERP-1\",\"title\":\"Entrega\",\"priority\":4,"
                + "\"description\":\"d\",\"dueAt\":\"2027-01-01T10:00:00Z\"}");
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
        assertNotNull(created.getResponse().getHeader("ETag"));
        assertEquals(36, id.length());
        mvc.perform(get(base + "/tasks/" + id).with(as("alice"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.externalId").value("ERP-1")).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.completed").doesNotExist()).andExpect(jsonPath("$.dependsOn", hasSize(0)));
        send(post(base + "/tasks"), as("alice"), "{\"externalId\":\"ERP-1\",\"title\":\"x\",\"priority\":1}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_EXTERNAL_ID"));
        mvc.perform(get(base + "/tasks?externalId=ERP-1").with(as("alice")))
                .andExpect(jsonPath("$.items[*].id", contains(id))).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(base + "/tasks?externalId=nada").with(as("alice")))
                .andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.total").value(0));
        // o id do cliente não é mais aceito no corpo; nem campos de estado
        send(post(base + "/tasks"), as("alice"), "{\"id\":7,\"title\":\"x\",\"priority\":1}")
                .andExpect(status().isBadRequest());
        send(post(base + "/tasks"), as("alice"), "{\"externalId\":\"  \",\"title\":\"x\",\"priority\":1}")
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void listagemSempreEmPaginas() throws Exception {
        for (int i = 1; i <= 55; i++) {
            create("t" + i, i % 2 + 1);
        }
        mvc.perform(get(base + "/tasks").with(as("alice"))).andExpect(jsonPath("$.items", hasSize(50)))
                .andExpect(jsonPath("$.total").value(55)).andExpect(jsonPath("$.page").value(0));
        mvc.perform(get(base + "/tasks?page=1").with(as("alice"))).andExpect(jsonPath("$.items", hasSize(5)));
        mvc.perform(get(base + "/tasks?priority=2&size=3").with(as("alice")))
                .andExpect(jsonPath("$.items[*].title", contains("t1", "t3", "t5")))
                .andExpect(jsonPath("$.total").value(28));
        for (String ruim : new String[] {"size=0", "size=201", "page=-1", "page=2147483647"}) {
            mvc.perform(get(base + "/tasks?" + ruim).with(as("alice"))).andExpect(status().isUnprocessableEntity());
        }
    }

    @Test
    void alteracaoExigeIfMatch() throws Exception {
        String id = create("t", 3);
        String lido = etag(id);
        send(patch(base + "/tasks/" + id), as("alice"), "{\"priority\":5}")
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
        send(patch(base + "/tasks/" + id).header("If-Match", "*"), as("alice"), "{\"priority\":5}")
                .andExpect(status().isPreconditionRequired());
        String novo = send(patch(base + "/tasks/" + id).header("If-Match", lido), as("alice"), "{\"priority\":5}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.priority").value(5))
                .andReturn().getResponse().getHeader("ETag");
        send(patch(base + "/tasks/" + id).header("If-Match", lido), as("alice"), "{\"priority\":1}")
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.taskId").value(id))
                .andExpect(jsonPath("$.message", containsString(id)));
        send(patch(base + "/tasks/" + id + "/status"), as("alice"), "{\"status\":\"IN_PROGRESS\"}")
                .andExpect(status().isPreconditionRequired());
        send(patch(base + "/tasks/" + id + "/status").header("If-Match", novo), as("alice"),
                "{\"status\":\"IN_PROGRESS\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(delete(base + "/tasks/" + id).with(as("alice"))).andExpect(status().isPreconditionRequired());
        mvc.perform(delete(base + "/tasks/" + id).with(as("alice")).header("If-Match", novo))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(delete(base + "/tasks/" + id).with(as("alice")).header("If-Match", etag(id)))
                .andExpect(status().isNoContent());
        mvc.perform(get(base + "/tasks/" + id).with(as("alice"))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.taskId").value(id));
    }

    @Test
    void historicoTrazOAutorESobreviveAExclusao() throws Exception {
        member("bob", "MEMBER");
        String id = create("t", 3);
        send(patch(base + "/tasks/" + id).header("If-Match", etag(id)), as("bob"), "{\"priority\":5}")
                .andExpect(status().isOk());
        mvc.perform(delete(base + "/tasks/" + id).with(as("alice")).header("If-Match", etag(id)))
                .andExpect(status().isNoContent());
        mvc.perform(get(base + "/tasks/" + id + "/history").with(as("alice"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", contains("CREATED", "CHANGED", "DELETED")))
                .andExpect(jsonPath("$[*].actor", contains("alice", "bob", "alice")));
        mvc.perform(get(base + "/tasks/00000000-0000-0000-0000-000000000009/history").with(as("alice")))
                .andExpect(status().isNotFound());
    }

    @Test
    void dependenciasUsamUuidsInclusiveNosErros() throws Exception {
        String a = create("a", 3);
        String b = create("b", 3);
        send(post(base + "/tasks/" + a + "/dependencies"), as("alice"), "{\"dependsOn\":\"" + b + "\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(a))
                .andExpect(jsonPath("$.dependsOn", contains(b))).andExpect(jsonPath("$.pending", contains(b)))
                .andExpect(jsonPath("$.blocked").value(true));
        mvc.perform(get(base + "/tasks/" + a).with(as("alice"))).andExpect(jsonPath("$.dependsOn", contains(b)))
                .andExpect(jsonPath("$.blocked").value(true));
        String ciclo = send(post(base + "/tasks/" + b + "/dependencies"), as("alice"),
                "{\"dependsOn\":\"" + a + "\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CIRCULAR_DEPENDENCY"))
                .andReturn().getResponse().getContentAsString();
        // nenhum id interno (>= 1.000.000.000) aparece no erro
        assertFalse(ciclo.matches("(?s).*\\b1\\d{9}\\b.*"), ciclo);
        assertTrue(ciclo.contains(a) && ciclo.contains(b), ciclo);
        send(post(base + "/tasks/" + a + "/dependencies"), as("alice"),
                "{\"dependsOn\":\"00000000-0000-0000-0000-000000000009\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("UNKNOWN_DEPENDENCY"));
        mvc.perform(delete(base + "/tasks/" + b).with(as("alice")).header("If-Match", etag(b)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.dependents", contains(a)));
        mvc.perform(delete(base + "/tasks/" + a + "/dependencies/00000000-0000-0000-0000-000000000009")
                .with(as("alice"))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_NOT_FOUND"));
        mvc.perform(delete(base + "/tasks/" + b + "/dependencies/" + a).with(as("alice")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.dependencyId").value(a));
        mvc.perform(delete(base + "/tasks/" + a + "/dependencies/" + b).with(as("alice")))
                .andExpect(status().isNoContent());
        mvc.perform(get(base + "/tasks/" + a + "/dependencies").with(as("alice")))
                .andExpect(jsonPath("$.dependsOn", hasSize(0)));
    }

    @Test
    void filasDevolvemUuidsPaginados() throws Exception {
        String baixa = create("baixa", 1);
        String alta = create("alta", 5);
        create("{\"title\":\"vencida\",\"priority\":2,\"dueAt\":\"2020-01-01T00:00:00Z\"}");
        mvc.perform(get(base + "/queues/pending?size=2").with(as("alice")))
                .andExpect(jsonPath("$.items[0]").value(alta)).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items", hasSize(2)));
        mvc.perform(get(base + "/queues/pending?strategy=CONTEXTUAL&urgentWindowMinutes=10&page=1&size=2")
                .with(as("alice"))).andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(get(base + "/queues/overdue").with(as("alice"))).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0]", not(baixa)));
        mvc.perform(get(base + "/queues/urgent?now=2019-12-31T23:50:00Z&urgentWindowMinutes=15").with(as("alice")))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(base + "/queues/pending?page=9").with(as("alice"))).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void cadaPapelSoFazOQuePode() throws Exception {
        member("viewer", "VIEWER");
        member("courier", "COURIER");
        member("member", "MEMBER");
        member("manager", "MANAGER");
        String id = create("t", 3);
        mvc.perform(get(base + "/tasks/" + id).with(as("viewer"))).andExpect(status().isOk());
        send(post(base + "/tasks"), as("viewer"), "{\"title\":\"x\",\"priority\":1}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.permission").value("TASK_WRITE"));
        send(patch(base + "/tasks/" + id + "/status").header("If-Match", etag(id)), as("viewer"),
                "{\"status\":\"IN_PROGRESS\"}").andExpect(status().isForbidden());
        send(patch(base + "/tasks/" + id + "/status").header("If-Match", etag(id)), as("courier"),
                "{\"status\":\"IN_PROGRESS\"}").andExpect(status().isOk());
        send(patch(base + "/tasks/" + id).header("If-Match", etag(id)), as("courier"), "{\"title\":\"y\"}")
                .andExpect(status().isForbidden());
        send(patch(base + "/tasks/" + id).header("If-Match", etag(id)), as("member"), "{\"title\":\"y\"}")
                .andExpect(status().isOk());
        mvc.perform(delete(base + "/tasks/" + id).with(as("member")).header("If-Match", etag(id)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.permission").value("TASK_DELETE"));
        mvc.perform(delete(base + "/tasks/" + id).with(as("manager")).header("If-Match", etag(id)))
                .andExpect(status().isNoContent());
    }

    @Test
    void organizacoesNaoEnxergamAsTarefasUmasDasOutras() throws Exception {
        String tarefaAcme = create("da acme", 3);
        String globex = createOrg("bob", "globex");
        String tarefaGlobex = JsonPath.read(send(post("/api/v1/organizations/" + globex + "/tasks"), as("bob"),
                "{\"externalId\":\"X\",\"title\":\"da globex\",\"priority\":3}").andReturn().getResponse()
                .getContentAsString(), "$.id");
        // UUID de outra organização pela URL da própria: 404, sem revelar que existe
        mvc.perform(get(base + "/tasks/" + tarefaGlobex).with(as("alice"))).andExpect(status().isNotFound());
        send(post(base + "/tasks/" + tarefaAcme + "/dependencies"), as("alice"),
                "{\"dependsOn\":\"" + tarefaGlobex + "\"}").andExpect(status().isUnprocessableEntity());
        // pela URL da outra: não participa, 404
        mvc.perform(get("/api/v1/organizations/" + globex + "/tasks/" + tarefaGlobex).with(as("alice")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ORGANIZATION_NOT_FOUND"));
        mvc.perform(get(base + "/tasks").with(as("alice"))).andExpect(jsonPath("$.items[*].title",
                contains("da acme")));
        // o mesmo externalId pode existir em organizações diferentes
        send(post(base + "/tasks"), as("alice"), "{\"externalId\":\"X\",\"title\":\"x\",\"priority\":1}")
                .andExpect(status().isCreated());
        // e as rotas antigas não enxergam o v1 (nem o v1, as antigas)
        mvc.perform(get("/api/tasks")).andExpect(jsonPath("$", hasSize(0)));
        send(post("/api/tasks"), as("ignorado"), "{\"id\":1,\"title\":\"legada\",\"priority\":3}")
                .andExpect(status().isCreated());
        mvc.perform(get(base + "/tasks").with(as("alice"))).andExpect(jsonPath("$.total").value(2));
        // um id interno do v1 não pode ser tomado pelas rotas antigas
        Integer interno = jdbc.queryForObject("SELECT task_id FROM task_identities WHERE public_id = ?::uuid",
                Integer.class, tarefaAcme);
        send(post("/api/tasks"), as("ignorado"), "{\"id\":" + interno + ",\"title\":\"x\",\"priority\":3}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_TASK"));
        mvc.perform(get("/api/tasks/" + interno)).andExpect(status().isNotFound());
    }

    @Test
    void rotasAntigasAvisamQueSaoObsoletas() throws Exception {
        mvc.perform(get("/api/tasks")).andExpect(status().isOk()).andExpect(header().string("Deprecation", "true"))
                .andExpect(header().string("Sunset", containsString("2027")))
                .andExpect(header().string("Link", containsString("successor-version")));
        mvc.perform(get(base + "/tasks").with(as("alice"))).andExpect(header().doesNotExist("Deprecation"));
        send(post("/api/v1/prioritization/rank"), as("alice"), "{\"tasks\":[]}").andExpect(status().isOk());
        mvc.perform(post("/api/v1/prioritization/rank").contentType(MediaType.APPLICATION_JSON)
                .content("{\"tasks\":[]}")).andExpect(status().isUnauthorized());
    }
}
