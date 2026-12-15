package com.taskmind.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.CircularDependencyException;
import com.taskmind.api.domain.exception.InvalidTaskTransitionException;
import com.taskmind.api.domain.exception.TaskHasDependentsException;
import com.taskmind.api.support.IntegrationTest;
import com.taskmind.api.tenancy.TenantContext;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Concorrência real: várias threads, cada uma com a própria conexão e transação, contra o PostgreSQL. Cada teste
 * dispara operações que, juntas, quebrariam uma regra, e confere que exatamente uma combinação válida venceu. É o
 * que o {@code synchronized} antigo garantia só dentro de uma JVM e o advisory lock garante entre instâncias.
 */
@IntegrationTest
class TaskServiceConcurrencyTest {

    private static final int ROUNDS = 10;

    @Autowired
    private TaskService service;

    @Autowired
    private JdbcTemplate jdbc;

    private ExecutorService pool;

    /** As rotas antigas rodam na organização legada; aqui, chamando o serviço direto, o escopo é aberto à mão. */
    private TenantContext.Scope scope;

    @BeforeEach
    void startPool() {
        pool = Executors.newFixedThreadPool(8);
        scope = TenantContext.open(TenantContext.LEGACY_ORGANIZATION, null);
    }

    @AfterEach
    void stopPool() {
        pool.shutdownNow();
        scope.close();
    }

    private void reset() {
        try (TenantContext.Scope dono = TenantContext.suspend()) { // limpeza como dono das tabelas
            jdbc.execute("TRUNCATE TABLE task_history, task_dependencies, tasks, task_identities");
        }
    }

    private static Task t(int id) {
        return new Task(id, "Tarefa " + id, 3, false);
    }

    /** Dispara as ações juntas e devolve quantas terminaram sem a exceção "esperada" (a perdedora da corrida). */
    private int race(List<Callable<Void>> actions, Class<? extends RuntimeException> expectedLoss) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (Callable<Void> action : actions) {
            results.add(pool.submit(() -> {
                start.await();
                try (TenantContext.Scope s = TenantContext.open(TenantContext.LEGACY_ORGANIZATION, null)) {
                    action.call();
                    return true;
                } catch (RuntimeException e) {
                    if (expectedLoss.isInstance(e)) {
                        return false;
                    }
                    throw e;
                }
            }));
        }
        start.countDown();
        int ok = 0;
        for (Future<Boolean> f : results) {
            ok += f.get(30, TimeUnit.SECONDS) ? 1 : 0;
        }
        return ok;
    }

    @Test
    void inclusoesSimultaneasEmAnelNuncaFormamCiclo() throws Exception {
        int n = 8;
        for (int round = 0; round < ROUNDS; round++) {
            reset();
            for (int id = 1; id <= n; id++) {
                service.add(t(id));
            }
            List<Callable<Void>> actions = new ArrayList<>();
            for (int id = 1; id <= n; id++) {
                int from = id;
                int to = id % n + 1; // 1->2, ..., 8->1: as oito juntas formam um ciclo
                actions.add(() -> {
                    service.addDependency(from, to);
                    return null;
                });
            }
            assertEquals(n - 1, race(actions, CircularDependencyException.class),
                    "rodada " + round + ": só n-1 arestas cabem sem fechar o ciclo");
        }
    }

    /** Concluir a dependente e reabrir a dependência ao mesmo tempo: as duas juntas violariam a invariante. */
    @Test
    void concluirEReabrirAoMesmoTempoNuncaDeixamConcluidaComPendencia() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            reset();
            service.add(t(1));
            service.add(t(2));
            service.addDependency(2, 1);
            service.changeStatus(1, TaskStatus.COMPLETED);
            int ok = race(List.of(
                    () -> {
                        service.changeStatus(2, TaskStatus.COMPLETED);
                        return null;
                    },
                    () -> {
                        service.changeStatus(1, TaskStatus.PENDING);
                        return null;
                    }), InvalidTaskTransitionException.class);
            assertEquals(1, ok, "rodada " + round + ": exatamente uma das duas mudanças pode vencer");
            boolean dependenteConcluida = service.get(2).status() == TaskStatus.COMPLETED;
            boolean dependenciaConcluida = service.get(1).status() == TaskStatus.COMPLETED;
            assertTrue(!dependenteConcluida || dependenciaConcluida, "concluída com pré-requisito em aberto");
        }
    }

    /** Excluir uma tarefa enquanto outra passa a depender dela: ou a exclusão vence, ou a dependência. */
    @Test
    void excluirEDependerAoMesmoTempoNaoDeixaDependenciaOrfa() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            reset();
            service.add(t(1));
            service.add(t(2));
            int ok = race(List.of(
                    () -> {
                        service.delete(1);
                        return null;
                    },
                    () -> {
                        service.addDependency(2, 1);
                        return null;
                    }), RuntimeException.class);
            assertEquals(1, ok, "rodada " + round);
            boolean existe = !jdbc.queryForList("SELECT id FROM tasks WHERE id = 1").isEmpty();
            int arestas = jdbc.queryForObject("SELECT count(*) FROM task_dependencies", Integer.class);
            assertEquals(existe ? 1 : 0, arestas, "rodada " + round + ": aresta sem a tarefa ou tarefa sem a aresta");
        }
    }

    @Test
    void exclusaoComDependenteContinuaRecusada() {
        reset();
        service.add(t(1));
        service.add(t(2));
        service.addDependency(2, 1);
        org.junit.jupiter.api.Assertions.assertThrows(TaskHasDependentsException.class, () -> service.delete(1));
    }
}
