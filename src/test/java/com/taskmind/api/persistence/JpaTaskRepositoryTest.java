package com.taskmind.api.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.repository.StoredTask;
import com.taskmind.api.repository.TaskRepository;
import com.taskmind.api.repository.TaskRepositoryContractTest;
import com.taskmind.api.support.IntegrationTest;
import com.taskmind.api.tenancy.TenantContext;
import java.time.Instant;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * O contrato de {@code TaskRepository} contra o PostgreSQL real, mais o que só o banco garante: controle otimista e
 * restrições do esquema como última linha de defesa.
 */
@IntegrationTest
class JpaTaskRepositoryTest extends TaskRepositoryContractTest {

    @Autowired
    private JpaTaskRepository jpa;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aceitaMaisIdsDoQueOLimiteDeParametrosDoPostgres() {
        jpa.save(new StoredTask(new Task(70_000, "t", 3, TaskStatus.COMPLETED), null, Instant.EPOCH, Instant.EPOCH,
                null, Instant.EPOCH, Set.of()));
        assertEquals(Set.of(70_000), jpa.findCompletedIds(IntStream.rangeClosed(1, 70_000).boxed().toList()));
    }

    @Autowired
    private PlatformTransactionManager txManager;

    @Override
    protected TaskRepository newRepository() {
        return jpa; // o banco já foi esvaziado pela fixture de @IntegrationTest
    }

    @Override
    protected int savesPerThread() {
        return 25;
    }

    @Test
    void gravacaoSobreVersaoVelhaEhRecusada() {
        jpa.save(stored(1, 1));
        TransactionTemplate tx = new TransactionTemplate(txManager);
        TransactionTemplate outra = new TransactionTemplate(txManager);
        outra.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThrows(ObjectOptimisticLockingFailureException.class, () -> tx.executeWithoutResult(status -> {
            StoredTask lida = jpa.findById(1).orElseThrow();           // esta transação lê a versão 0
            outra.executeWithoutResult(s -> jpa.save(stored(1, 5)));  // outra grava e confirma a versão 1
            jpa.save(new StoredTask(new Task(1, "minha", 2, false), null, lida.createdAt(), lida.updatedAt(),
                    null, null, Set.of()));                           // grava sobre a versão 0: conflito no commit
        }));
        assertEquals(5, jpa.findById(1).orElseThrow().task().priority()); // a gravação confirmada não foi perdida
    }

    @Test
    void bancoRecusaExcluirTarefaDeQueOutraDepende() {
        jpa.save(stored(1, 1));
        jpa.save(withStatus(2, TaskStatus.PENDING, 1));
        assertThrows(DataIntegrityViolationException.class, () -> jpa.deleteById(1));
    }

    @Test
    void restricoesDoEsquemaBarramDadosInvalidosMesmoSemPassarPeloDominio() {
        String insert = "INSERT INTO tasks (id, title, priority, status, created_at, updated_at, completed_at) "
                + "VALUES (?, ?, ?, ?, now(), now(), ?)";
        // SQL cru como dono das tabelas: dentro da organização, a política de RLS recusaria antes das restrições
        try (TenantContext.Scope dono = TenantContext.suspend()) {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(insert, 1, "x", 9, "PENDING", null));
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(insert, 1, " ", 3, "PENDING", null));
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(insert, 1, "x", 3, "BLOCKED", null));
            assertThrows(DataIntegrityViolationException.class,
                    () -> jdbc.update(insert, 1, "x", 3, "COMPLETED", null)); // concluída sem completed_at
            assertThrows(DataIntegrityViolationException.class,
                    () -> jdbc.update(insert, 1, "x", 3, "PENDING", java.sql.Timestamp.from(Instant.now())));
        }
        jpa.save(stored(1, 1));
        try (TenantContext.Scope dono = TenantContext.suspend()) {
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                    "INSERT INTO task_dependencies (task_id, position, depends_on_id) VALUES (1, 0, 1)"));
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                    "INSERT INTO task_dependencies (task_id, position, depends_on_id) VALUES (1, 0, 99)"));
        }
    }

    @Test
    void instantesSaoGuardadosEmMicrossegundos() {
        Instant comNanos = Instant.parse("2026-12-24T18:30:00.123456789Z");
        jpa.save(new StoredTask(new Task(1, "a", 3, false), null, comNanos, comNanos, comNanos, null, Set.of()));
        assertEquals(Instant.parse("2026-12-24T18:30:00.123456Z"), jpa.findById(1).orElseThrow().dueAt());
    }
}
