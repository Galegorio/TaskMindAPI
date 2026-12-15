package com.taskmind.api.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;

/**
 * Teste de integração: a aplicação inteira, com MockMvc, contra o PostgreSQL de
 * {@link TestcontainersConfiguration}.
 *
 * <p>O limite de requisições fica desligado (os testes disparam rajadas de propósito). Antes de cada teste o banco é
 * esvaziado por esta fixture ({@code TRUNCATE}), menos a organização legada: é assim que os testes começam do
 * zero, sem um método de limpeza exposto na aplicação.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = "taskmind.rate-limit.enabled=false")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Sql(statements = {
    "TRUNCATE TABLE task_history, task_dependencies, tasks, task_identities, memberships",
    "DELETE FROM organizations WHERE id <> '00000000-0000-0000-0000-000000000000'"},
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
public @interface IntegrationTest {
}
