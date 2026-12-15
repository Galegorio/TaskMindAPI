package com.taskmind.api.web;

import static com.taskmind.api.web.V1OrganizationsTest.as;
import static com.taskmind.api.web.V1OrganizationsTest.platformAdmin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.taskmind.api.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Cotas do {@code /api/v1} (com limites pequenos) e as rotas antigas desligadas. */
@IntegrationTest
@TestPropertySource(properties = {
    "taskmind.quotas.organizations-per-user=1",
    "taskmind.quotas.members-per-organization=2",
    "taskmind.quotas.tasks-per-organization=1",
    "taskmind.legacy-api.enabled=false"})
class V1QuotasAndLegacyShutdownTest {

    @Autowired
    private MockMvc mvc;

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor user, String json)
            throws Exception {
        return mvc.perform(request.with(user).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void cotasBarramOExcesso() throws Exception {
        String org = JsonPath.read(send(post("/api/v1/organizations"), as("alice"), "{\"slug\":\"a\",\"name\":\"A\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        send(post("/api/v1/organizations"), as("alice"), "{\"slug\":\"b\",\"name\":\"B\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.limit").value(1));
        // o administrador da plataforma não tem cota de organizações
        send(post("/api/v1/organizations"), platformAdmin("root"), "{\"slug\":\"r1\",\"name\":\"R\"}")
                .andExpect(status().isCreated());
        send(post("/api/v1/organizations"), platformAdmin("root"), "{\"slug\":\"r2\",\"name\":\"R\"}")
                .andExpect(status().isCreated());
        String base = "/api/v1/organizations/" + org;
        send(put(base + "/members/bob"), as("alice"), "{\"role\":\"VIEWER\"}").andExpect(status().isCreated());
        send(put(base + "/members/carol"), as("alice"), "{\"role\":\"VIEWER\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        // mudar o papel de quem já é membro não conta como membro novo
        send(put(base + "/members/bob"), as("alice"), "{\"role\":\"MEMBER\"}").andExpect(status().isOk());
        send(post(base + "/tasks"), as("alice"), "{\"title\":\"t\",\"priority\":1}").andExpect(status().isCreated());
        send(post(base + "/tasks"), as("alice"), "{\"title\":\"t\",\"priority\":1}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
    }

    @Test
    void rotasAntigasDesligadasRespondem410() throws Exception {
        mvc.perform(get("/api/tasks")).andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("LEGACY_API_DISABLED"))
                .andExpect(header().string("Deprecation", "true"));
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/health")).andExpect(status().isOk()); // sonda: fora do desligamento
    }
}
