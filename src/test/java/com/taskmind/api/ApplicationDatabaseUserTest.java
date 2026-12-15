package com.taskmind.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.taskmind.api.support.TestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A API como roda no docker compose: migrações com o dono das tabelas, aplicação com um login comum, membro de
 * {@code taskmind_application} (migração V6), sem superusuário e sem posse das tabelas.
 */
@SpringBootTest(properties = {"taskmind.rate-limit.store=database", "taskmind.rate-limit.capacity=1000"})
@AutoConfigureMockMvc
class ApplicationDatabaseUserTest {

    private static final String LOGIN = "taskmind_api_test";
    private static final String PASSWORD = "senha-do-teste";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    private static RequestPostProcessor as(String subject) {
        return jwt().jwt(j -> j.subject(subject));
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws SQLException {
        PostgreSQLContainer pg = TestcontainersConfiguration.postgres();
        try (Connection owner = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
                Statement sql = owner.createStatement()) {
            sql.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'taskmind_application')"
                    + " THEN CREATE ROLE taskmind_application NOLOGIN; END IF;"
                    + " IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + LOGIN + "')"
                    + " THEN CREATE ROLE " + LOGIN + " LOGIN PASSWORD '" + PASSWORD + "'; END IF; END $$");
            sql.execute("GRANT taskmind_application TO " + LOGIN);
        }
        registry.add("spring.datasource.url", pg::getJdbcUrl);
        registry.add("spring.datasource.username", () -> LOGIN);
        registry.add("spring.datasource.password", () -> PASSWORD);
        registry.add("spring.flyway.url", pg::getJdbcUrl);
        registry.add("spring.flyway.user", pg::getUsername);
        registry.add("spring.flyway.password", pg::getPassword);
    }

    @Test
    void conectaSemPoderesDeAdministrador() {
        assertEquals(LOGIN, jdbc.queryForObject("SELECT current_user", String.class));
        assertFalse(jdbc.queryForObject(
                "SELECT rolsuper OR rolcreaterole OR rolbypassrls FROM pg_roles WHERE rolname = current_user",
                Boolean.class));
        assertEquals(0L, jdbc.queryForObject(
                "SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tableowner = current_user",
                Long.class));
    }

    @Test
    void fluxoCompletoFuncionaEForaDaOrganizacaoNaoSeVeNenhumaTarefa() throws Exception {
        String org = JsonPath.read(mvc.perform(post("/api/v1/organizations").with(as("dona"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"slug\":\"app-user\",\"name\":\"Org\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        String base = "/api/v1/organizations/" + org;
        var created = mvc.perform(post(base + "/tasks").with(as("dona")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"T\",\"priority\":3}")).andExpect(status().isCreated()).andReturn();
        String task = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        // fora de uma organização, o login não é dono: as políticas valem e nenhuma tarefa aparece
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM tasks", Long.class));

        mvc.perform(get("/api/tasks")).andExpect(status().isOk()); // rotas antigas, na organização legada
        mvc.perform(delete(base + "/tasks/" + task).with(as("dona"))
                .header("If-Match", created.getResponse().getHeader("ETag"))).andExpect(status().isNoContent());
        // excluir a organização apaga histórico e identidades dentro do escopo dela
        mvc.perform(delete(base).with(as("dona"))).andExpect(status().isNoContent());
    }
}
