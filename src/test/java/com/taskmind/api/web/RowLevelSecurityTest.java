package com.taskmind.api.web;

import static com.taskmind.api.web.V1OrganizationsTest.as;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.taskmind.api.support.IntegrationTest;
import com.taskmind.api.tenancy.TenantContext;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Row-Level Security: com uma organização em vigor, o próprio PostgreSQL esconde e protege as linhas das outras,
 * mesmo numa consulta que esqueça o filtro de organização.
 */
@IntegrationTest
class RowLevelSecurityTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID acme;
    private UUID globex;

    private UUID org(String owner, String slug) throws Exception {
        String body = mvc.perform(post("/api/v1/organizations").with(as(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"slug\":\"" + slug + "\",\"name\":\"Org\"}")).andReturn().getResponse()
                .getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    private void task(UUID org, String owner, String title) throws Exception {
        mvc.perform(post("/api/v1/organizations/" + org + "/tasks").with(as(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"" + title + "\",\"priority\":3}"))
                .andExpect(status().isCreated());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    @BeforeEach
    void dados() throws Exception {
        acme = org("alice", "acme");
        globex = org("bob", "globex");
        task(acme, "alice", "A1");
        task(acme, "alice", "A2");
        task(globex, "bob", "G1");
    }

    @Test
    void consultaSemFiltroSoEnxergaAOrganizacaoEmVigor() {
        try (TenantContext.Scope ignored = TenantContext.open(acme, "teste")) {
            assertEquals(2, count("tasks"));
            assertEquals(2, count("task_identities"));
            assertEquals(2, count("task_history"));
        }
        try (TenantContext.Scope ignored = TenantContext.open(globex, "teste")) {
            assertEquals(1, count("tasks"));
            assertEquals(List.of("G1"), jdbc.queryForList("SELECT title FROM tasks", String.class));
        }
        assertEquals(3, count("tasks")); // fora de escopo: usuário de login, dono das tabelas
    }

    @Test
    void escritaComOutraOrganizacaoERecusadaPeloBanco() {
        try (TenantContext.Scope ignored = TenantContext.open(acme, "teste")) {
            assertThrows(DataAccessException.class, () -> jdbc.update(
                    "INSERT INTO task_identities (task_id, organization_id) VALUES (2000000000, ?)", globex));
            assertEquals(0, jdbc.update("UPDATE tasks SET title = 'invadido' WHERE title = 'G1'"));
            assertEquals(0, jdbc.update("DELETE FROM task_history WHERE organization_id = ?", globex));
        }
        assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM tasks WHERE title = 'G1'", Long.class));
    }

    @Test
    void conexaoDevolvidaAoPoolNaoLevaAOrganizacao() {
        try (TenantContext.Scope ignored = TenantContext.open(acme, "teste")) {
            assertEquals("taskmind_tenant", jdbc.queryForObject("SELECT current_user", String.class));
        }
        assertEquals("", jdbc.queryForObject("SELECT current_setting('taskmind.organization', true)", String.class));
        assertEquals(3, count("tasks"));
    }
}
