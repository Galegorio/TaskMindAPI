package com.taskmind.api.web;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** {@code /api/v1}: autenticação, organizações, membros e papéis, pela pilha HTTP completa. */
@IntegrationTest
class V1OrganizationsTest {

    @Autowired
    private MockMvc mvc;

    static RequestPostProcessor as(String subject) {
        return jwt().jwt(j -> j.subject(subject));
    }

    static RequestPostProcessor platformAdmin(String subject) {
        return jwt().jwt(j -> j.subject(subject)
                .claim("realm_access", Map.of("roles", List.of("taskmind-platform-admin"))));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor user, String json)
            throws Exception {
        return mvc.perform(request.with(user).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Cria a organização como {@code owner} e devolve o id. */
    String org(String owner, String slug) throws Exception {
        String body = send(post("/api/v1/organizations"), as(owner), "{\"slug\":\"" + slug + "\",\"name\":\"Org\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    ResultActions member(String org, String by, String subject, String role) throws Exception {
        return send(put("/api/v1/organizations/" + org + "/members/" + subject), as(by),
                "{\"role\":\"" + role + "\"}");
    }

    @Test
    void semTokenOuComTokenRuim401EmJson() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        // sem provedor configurado, todo token de verdade é recusado (nos testes, o jwt() pula a decodificação)
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer abc.def.ghi"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/organizations")).andExpect(status().isUnauthorized());
    }

    @Test
    void meDizQuemEstaAutenticado() throws Exception {
        mvc.perform(get("/api/v1/me").with(as("alice"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("alice")).andExpect(jsonPath("$.platformAdmin").value(false));
        mvc.perform(get("/api/v1/me").with(platformAdmin("root")))
                .andExpect(jsonPath("$.platformAdmin").value(true));
    }

    @Test
    void criadorViraDonoEListaSoAsSuas() throws Exception {
        String acme = org("alice", "acme");
        org("bob", "globex");
        mvc.perform(get("/api/v1/organizations").with(as("alice"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].slug", contains("acme")))
                .andExpect(jsonPath("$.items[0].role").value("OWNER"))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.size").value(50));
        mvc.perform(get("/api/v1/organizations/" + acme).with(as("alice"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("acme"));
        send(post("/api/v1/organizations"), as("carol"), "{\"slug\":\"acme\",\"name\":\"Outra\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_ORGANIZATION"));
        send(post("/api/v1/organizations"), as("carol"), "{\"slug\":\"Com Espaço\",\"name\":\"x\"}")
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/organizations?size=201").with(as("alice")))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void quemNaoParticipaRecebe404ExistaOuNao() throws Exception {
        String acme = org("alice", "acme");
        mvc.perform(get("/api/v1/organizations/" + acme).with(as("mallory"))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORGANIZATION_NOT_FOUND"));
        mvc.perform(get("/api/v1/organizations/00000000-0000-0000-0000-00000000abcd").with(as("mallory")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ORGANIZATION_NOT_FOUND"));
        mvc.perform(get("/api/v1/organizations/nao-e-uuid").with(as("alice"))).andExpect(status().isBadRequest());
    }

    @Test
    void administradorDaPlataformaEntraEmQualquerOrganizacao() throws Exception {
        String acme = org("alice", "acme");
        mvc.perform(get("/api/v1/organizations/" + acme).with(platformAdmin("root"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value(nullValue()));
        member(acme, "alice", "bob", "VIEWER").andExpect(status().isCreated());
        send(put("/api/v1/organizations/" + acme + "/members/carol"), platformAdmin("root"),
                "{\"role\":\"OWNER\"}").andExpect(status().isCreated());
        // a organização legada existe e é acessível só a administradores
        mvc.perform(get("/api/v1/organizations/00000000-0000-0000-0000-000000000000").with(platformAdmin("root")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.slug").value("legacy"));
        mvc.perform(delete("/api/v1/organizations/00000000-0000-0000-0000-000000000000")
                .with(platformAdmin("root"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LEGACY_ORGANIZATION"));
    }

    @Test
    void papeisLimitamQuemMexeEmQuem() throws Exception {
        String acme = org("alice", "acme");
        member(acme, "alice", "adm", "ADMIN").andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("ADMIN"));
        member(acme, "adm", "mgr", "MANAGER").andExpect(status().isCreated());
        member(acme, "adm", "mgr", "MEMBER").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MEMBER"));
        // administrador não cria outro administrador nem dono, nem mexe em quem é
        member(acme, "adm", "x", "ADMIN").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        member(acme, "adm", "alice", "VIEWER").andExpect(status().isForbidden());
        // gerente vê a equipe, mas não a muda
        mvc.perform(get("/api/v1/organizations/" + acme + "/members").with(as("mgr")))
                .andExpect(status().isForbidden()); // mgr agora é MEMBER
        member(acme, "alice", "mgr", "MANAGER").andExpect(status().isOk());
        mvc.perform(get("/api/v1/organizations/" + acme + "/members?size=2").with(as("mgr")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.total").value(3));
        member(acme, "mgr", "y", "VIEWER").andExpect(status().isForbidden());
        // só o dono renomeia e exclui
        send(patch("/api/v1/organizations/" + acme), as("adm"), "{\"name\":\"Novo\"}")
                .andExpect(status().isForbidden());
        send(patch("/api/v1/organizations/" + acme), as("alice"), "{\"name\":\" Novo nome \"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Novo nome"))
                .andExpect(jsonPath("$.role").value("OWNER"));
        member(acme, "alice", "bob", "SUPERUSER").andExpect(status().isBadRequest());
    }

    @Test
    void organizacaoNuncaFicaSemDono() throws Exception {
        String acme = org("alice", "acme");
        mvc.perform(delete("/api/v1/organizations/" + acme + "/members/alice").with(as("alice")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAST_OWNER"));
        member(acme, "alice", "alice", "ADMIN").andExpect(status().isConflict());
        member(acme, "alice", "bob", "OWNER").andExpect(status().isCreated());
        member(acme, "bob", "alice", "VIEWER").andExpect(status().isOk());
        // qualquer membro pode sair; remover outro exige poder sobre o papel dele
        member(acme, "bob", "carol", "MEMBER").andExpect(status().isCreated());
        mvc.perform(delete("/api/v1/organizations/" + acme + "/members/bob").with(as("carol")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/organizations/" + acme + "/members/carol").with(as("carol")))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/organizations/" + acme + "/members/ninguem").with(as("bob")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
        mvc.perform(delete("/api/v1/organizations/" + acme + "/members/alice").with(as("bob")))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/organizations/" + acme).with(as("alice"))).andExpect(status().isNotFound());
    }

    @Test
    void excluirExigeOrganizacaoSemTarefas() throws Exception {
        String acme = org("alice", "acme");
        String task = JsonPath.read(send(post("/api/v1/organizations/" + acme + "/tasks"), as("alice"),
                "{\"title\":\"t\",\"priority\":3}").andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(delete("/api/v1/organizations/" + acme).with(as("alice"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORGANIZATION_NOT_EMPTY"));
        String etag = mvc.perform(get("/api/v1/organizations/" + acme + "/tasks/" + task).with(as("alice")))
                .andReturn().getResponse().getHeader("ETag");
        mvc.perform(delete("/api/v1/organizations/" + acme + "/tasks/" + task).with(as("alice"))
                .header("If-Match", etag)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/organizations/" + acme).with(as("alice"))).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/organizations/" + acme).with(as("alice"))).andExpect(status().isNotFound());
        // o slug fica livre de novo
        org("alice", "acme");
    }
}
