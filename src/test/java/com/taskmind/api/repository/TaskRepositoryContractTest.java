package com.taskmind.api.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.tenancy.TenantContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Contrato de {@link TaskRepository}, válido para qualquer implementação. Uma implementação nova (ex.: JPA) estende
 * esta classe e implementa {@link #newRepository()}; todos os testes abaixo passam a valer para ela.
 */
public abstract class TaskRepositoryContractTest {

    protected static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    protected TaskRepository repo;

    /** Repositório vazio a cada teste. */
    protected abstract TaskRepository newRepository();

    /** Gravações por thread no teste de concorrência (com banco, cada uma é uma transação: o padrão é menor). */
    protected int savesPerThread() {
        return 500;
    }

    /** Escopo de organização da thread do teste (o repositório persistente exige um; o em memória o ignora). */
    private TenantContext.Scope scope;

    @BeforeEach
    protected void setUpRepository() {
        scope = TenantContext.open(TenantContext.LEGACY_ORGANIZATION, null);
        repo = newRepository();
    }

    @AfterEach
    protected void closeScope() {
        scope.close();
    }

    protected static StoredTask stored(int id, int priority) {
        return new StoredTask(new Task(id, "Tarefa " + id, priority, false), null, T0, T0, null, null, Set.of());
    }

    protected static StoredTask withStatus(int id, TaskStatus status, Integer... deps) {
        Instant completedAt = status == TaskStatus.COMPLETED ? T0 : null;
        return new StoredTask(new Task(id, "Tarefa " + id, 3, status), null, T0, T0, null, completedAt,
                new LinkedHashSet<>(List.of(deps)));
    }

    private List<Integer> ids() {
        return repo.findAll().stream().map(s -> s.task().id()).toList();
    }

    @Test
    void comecaVazio() {
        assertEquals(List.of(), repo.findAll());
    }

    @Test
    void findAllDevolveNaOrdemDeCadastro() {
        repo.save(stored(3, 1));
        repo.save(stored(1, 1));
        repo.save(stored(2, 1));
        assertEquals(List.of(3, 1, 2), ids());
    }

    @Test
    void findFiltraEPagina() {
        for (int id = 1; id <= 5; id++) {
            repo.save(stored(id, id % 2 + 1).withDetails(null, id > 3 ? null : T0.plusSeconds(id)));
        }
        repo.save(withStatus(6, TaskStatus.COMPLETED));
        TaskFilter todas = new TaskFilter(null, null, null);
        assertEquals(List.of(3, 4), repo.find(todas, 2, 2).stream().map(s -> s.task().id()).toList());
        assertEquals(6, repo.count(todas));
        TaskFilter combinado = new TaskFilter(TaskStatus.PENDING, 2, T0.plusSeconds(3));
        assertEquals(List.of(1), repo.find(combinado, 0, 10).stream().map(s -> s.task().id()).toList());
        assertEquals(1, repo.count(combinado));
        assertThrows(IllegalArgumentException.class, () -> new TaskFilter(TaskStatus.BLOCKED, null, null));
    }

    @Test
    void historicoGuardaAOrdemESeparaAsTarefas() {
        List<TaskEvent> da1 = List.of(TaskEvent.created(stored(1, 3)), TaskEvent.deleted(1, T0));
        repo.appendHistory(da1);
        repo.appendHistory(List.of(TaskEvent.deleted(2, T0)));
        assertEquals(da1, repo.findHistory(1));
        assertEquals(List.of(), repo.findHistory(9));
    }

    @Test
    void saveSubstituiMantendoAPosicao() {
        repo.save(stored(1, 1));
        repo.save(stored(2, 1));
        repo.save(stored(1, 5));
        assertEquals(List.of(1, 2), ids());
        assertEquals(5, repo.findById(1).orElseThrow().task().priority());
    }

    @Test
    void findAllEUmaCopiaImutavel() {
        repo.save(stored(1, 1));
        List<StoredTask> antes = repo.findAll();
        repo.save(stored(2, 1));
        repo.deleteById(1);
        assertEquals(1, antes.size());
        assertThrows(UnsupportedOperationException.class, () -> antes.add(stored(9, 1)));
    }

    @Test
    void consultaEExclusao() {
        repo.save(stored(1, 1));
        assertTrue(repo.existsById(1));
        assertTrue(repo.findById(1).isPresent());
        assertFalse(repo.findById(2).isPresent());
        assertTrue(repo.deleteById(1));
        assertFalse(repo.deleteById(1));
        assertFalse(repo.existsById(1));
    }

    @Test
    void guardaTodosOsCamposEAOrdemDasDependencias() {
        repo.save(stored(1, 1));
        repo.save(stored(2, 1));
        repo.save(stored(3, 1));
        StoredTask completo = new StoredTask(new Task(4, "Completo", 5, TaskStatus.COMPLETED), "descrição",
                T0, T0.plusSeconds(60), Instant.parse("2026-12-24T18:30:00.123456Z"), T0.plusSeconds(60),
                new LinkedHashSet<>(List.of(3, 1, 2)));
        repo.save(completo);
        assertEquals(completo, repo.findById(4).orElseThrow());
        assertEquals(List.of(3, 1, 2), List.copyOf(repo.findById(4).orElseThrow().dependsOn()));
    }

    @Test
    void removerDependenciaDoMeioMantemAOrdemDasDemais() {
        for (int id = 1; id <= 4; id++) {
            repo.save(stored(id, 1));
        }
        repo.save(withStatus(5, TaskStatus.PENDING, 4, 1, 3, 2));
        repo.save(withStatus(5, TaskStatus.PENDING, 4, 3, 2));
        assertEquals(List.of(4, 3, 2), List.copyOf(repo.findById(5).orElseThrow().dependsOn()));
        repo.save(withStatus(5, TaskStatus.PENDING, 2, 4, 3, 1));
        assertEquals(List.of(2, 4, 3, 1), List.copyOf(repo.findById(5).orElseThrow().dependsOn()));
    }

    @Test
    void findOpenTrazSoAbertasNaOrdemDeCadastro() {
        repo.save(withStatus(4, TaskStatus.IN_PROGRESS));
        repo.save(withStatus(2, TaskStatus.COMPLETED));
        repo.save(withStatus(9, TaskStatus.PENDING));
        repo.save(withStatus(1, TaskStatus.CANCELLED));
        assertEquals(List.of(4, 9), repo.findOpen().stream().map(s -> s.task().id()).toList());
    }

    @Test
    void findDependentIdsNaOrdemDeCadastroDosDependentes() {
        repo.save(stored(1, 1));
        repo.save(stored(2, 1));
        repo.save(withStatus(7, TaskStatus.PENDING, 1));
        repo.save(withStatus(3, TaskStatus.PENDING, 2));
        repo.save(withStatus(5, TaskStatus.PENDING, 2, 1));
        assertEquals(List.of(7, 5), repo.findDependentIds(1));
        assertEquals(List.of(3, 5), repo.findDependentIds(2));
        assertEquals(List.of(), repo.findDependentIds(7));
    }

    @Test
    void findCompletedIdsDevolveSoAsConcluidasExistentes() {
        repo.save(withStatus(1, TaskStatus.COMPLETED));
        repo.save(withStatus(2, TaskStatus.PENDING));
        repo.save(withStatus(3, TaskStatus.CANCELLED));
        assertEquals(Set.of(1), repo.findCompletedIds(List.of(1, 2, 3, 99)));
        assertEquals(Set.of(), repo.findCompletedIds(List.of()));
    }

    @Test
    void fechamentoDoGrafoTrazRaizesAlcancaveisEFolhasComoChaves() {
        // 5 -> 4 -> 2 -> 1   e   3 -> 1 (fora do alcance de 5)
        repo.save(stored(1, 1));
        repo.save(withStatus(2, TaskStatus.PENDING, 1));
        repo.save(withStatus(3, TaskStatus.PENDING, 1));
        repo.save(withStatus(4, TaskStatus.PENDING, 2));
        repo.save(withStatus(5, TaskStatus.PENDING, 4));
        Map<Integer, Set<Integer>> closure = repo.findDependencyClosure(List.of(5, 99));
        assertEquals(Set.of(5, 4, 2, 1), closure.keySet()); // 99 não existe; 3 não é alcançável
        assertEquals(Set.of(4), closure.get(5));
        assertEquals(Set.of(), closure.get(1));
        assertEquals(Map.of(), repo.findDependencyClosure(List.of()));
    }

    @Test
    void lockDoGrafoPodeSerChamado() {
        repo.lockDependencyGraph();
        repo.save(stored(1, 1));
        assertTrue(repo.existsById(1));
    }

    /**
     * Recusado com {@link IllegalArgumentException} como causa raiz: num {@code @Repository} do Spring ela chega
     * embrulhada em {@code InvalidDataAccessApiUsageException}, a tradução padrão de uso indevido da API.
     */
    @Test
    void saveNuloERecusado() {
        Throwable e = assertThrows(RuntimeException.class, () -> repo.save(null));
        while (e.getCause() != null) {
            e = e.getCause();
        }
        assertTrue(e instanceof IllegalArgumentException, "causa raiz: " + e);
    }

    /** Várias threads gravando e lendo ao mesmo tempo (como dois serviços no mesmo repositório) não perdem dados. */
    @Test
    void acessoConcorrenteNaoPerdeDados() throws Exception {
        int threads = 8;
        int porThread = savesPerThread();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch largada = new CountDownLatch(1);
        try {
            List<Future<?>> tarefas = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int base = t * porThread;
                tarefas.add(pool.submit(() -> {
                    largada.await();
                    try (TenantContext.Scope s = TenantContext.open(TenantContext.LEGACY_ORGANIZATION, null)) {
                        for (int i = 0; i < porThread; i++) {
                            repo.save(stored(base + i, 1));
                            repo.findAll();
                        }
                    }
                    return null;
                }));
            }
            largada.countDown();
            for (Future<?> f : tarefas) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(threads * porThread, repo.findAll().size());
    }
}
