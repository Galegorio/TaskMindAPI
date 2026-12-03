package com.taskmind.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.exception.DuplicateTaskException;
import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.TaskHasDependentsException;
import com.taskmind.api.domain.exception.TaskNotFoundException;
import com.taskmind.api.domain.prioritization.ContextualPriorityStrategy;
import com.taskmind.api.domain.prioritization.DeadlinePriorityStrategy;
import com.taskmind.api.repository.InMemoryTaskRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TaskServiceManagementTest {

    private static final Instant T0 = Instant.parse("2026-12-02T12:00:00Z");

    /** Relógio que o teste controla. */
    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final MutableClock clock = new MutableClock(T0);
    private final TaskService service = new TaskService(new InMemoryTaskRepository(), clock);

    private static Task t(int id, int priority) {
        return new Task(id, "Tarefa " + id, priority, false);
    }

    private void add(int id, int priority, Duration dueFromNow) {
        service.create(t(id, priority), null, dueFromNow == null ? null : T0.plus(dueFromNow));
    }

    // ---------- cadastro, rastreio ----------

    @Test
    void criaComDescricaoPrazoETimestamps() {
        TaskView v = service.create(t(1, 3), "detalhe", T0.plusSeconds(3600));
        assertEquals("detalhe", v.description());
        assertEquals(T0, v.createdAt());
        assertEquals(T0, v.updatedAt());
        assertEquals(T0.plusSeconds(3600), v.dueAt());
        assertNull(v.completedAt());
        assertFalse(v.blocked());
    }

    @Test
    void criadaJaConcluidaTemCompletedAt() {
        TaskView v = service.create(new Task(1, "x", 3, true), null, null);
        assertEquals(T0, v.completedAt());
    }

    @Test
    void idDuplicadoEhRejeitado() {
        add(1, 3, null);
        assertThrows(DuplicateTaskException.class, () -> service.create(t(1, 5), null, null));
    }

    @Test
    void concluirPreencheECompletedAtReabrirLimpa() {
        add(1, 3, null);
        clock.advance(Duration.ofMinutes(5));
        TaskView done = service.transition(1, TaskStatus.COMPLETED);
        assertEquals(T0.plus(Duration.ofMinutes(5)), done.completedAt());
        assertEquals(T0.plus(Duration.ofMinutes(5)), done.updatedAt());
        assertEquals(T0, done.createdAt());
        clock.advance(Duration.ofMinutes(5));
        TaskView reopened = service.transition(1, TaskStatus.PENDING);
        assertNull(reopened.completedAt());
        assertEquals(T0.plus(Duration.ofMinutes(10)), reopened.updatedAt());
    }

    @Test
    void viewDeTarefaInexistenteLevantaNaoEncontrada() {
        assertThrows(TaskNotFoundException.class, () -> service.view(9));
    }

    @Test
    void listViewsMantemAOrdemEMarcaBloqueio() {
        add(2, 1, null);
        add(1, 1, null);
        service.addDependency(2, 1);
        List<TaskView> views = service.listViews();
        assertEquals(List.of(2, 1), views.stream().map(v -> v.task().id()).toList());
        assertTrue(views.get(0).blocked());
        assertFalse(views.get(1).blocked());
    }

    // ---------- edição ----------

    @Test
    void atualizaSoOsCamposInformados() {
        service.create(t(1, 3), "antes", T0.plusSeconds(60));
        clock.advance(Duration.ofMinutes(1));
        TaskView v = service.update(1, new TaskChanges("Novo título", null, null, null));
        assertEquals("Novo título", v.task().title());
        assertEquals(3, v.task().priority());
        assertEquals("antes", v.description());
        assertEquals(T0.plusSeconds(60), v.dueAt());
        assertEquals(T0.plus(Duration.ofMinutes(1)), v.updatedAt());

        TaskView w = service.update(1,
                new TaskChanges(null, 5, Optional.of("depois"), Optional.of(T0.plusSeconds(999))));
        assertEquals("Novo título", w.task().title());
        assertEquals(5, w.task().priority());
        assertEquals("depois", w.description());
        assertEquals(T0.plusSeconds(999), w.dueAt());
    }

    @Test
    void atualizacaoNaoMudaOEstadoNemOCompleted() {
        service.create(new Task(1, "x", 3, true), null, null);
        TaskView v = service.update(1, new TaskChanges(null, 2, null, null));
        assertEquals(TaskStatus.COMPLETED, v.task().status());
        assertTrue(v.task().completed());
    }

    @Test
    void atualizacaoVaziaNaoMexeEmNada() {
        add(1, 3, null);
        clock.advance(Duration.ofHours(1));
        TaskView v = service.update(1, new TaskChanges(null, null, null, null));
        assertEquals(T0, v.updatedAt());
    }

    @Test
    void atualizacaoComOsMesmosValoresTambemNaoMexeEmNada() {
        service.create(t(1, 3), "desc", T0.plusSeconds(60));
        clock.advance(Duration.ofHours(1));
        TaskView v = service.update(1,
                new TaskChanges(t(1, 3).title(), 3, Optional.of("desc"), Optional.of(T0.plusSeconds(60))));
        assertEquals(T0, v.updatedAt());
    }

    @Test
    void atualizacaoNulaERecusada() {
        add(1, 3, null);
        assertThrows(IllegalArgumentException.class, () -> service.update(1, null));
    }

    @Test
    void atualizacaoInvalidaLevantaEMantemATarefa() {
        add(1, 3, null);
        assertThrows(IllegalArgumentException.class, () -> service.update(1, new TaskChanges("  ", null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.update(1, new TaskChanges(null, 9, null, null)));
        assertEquals(t(1, 3), service.get(1));
        assertThrows(TaskNotFoundException.class, () -> service.update(9, new TaskChanges("x", null, null, null)));
    }

    // ---------- exclusão ----------

    @Test
    void excluiTarefaSemDependentes() {
        add(1, 3, null);
        add(2, 3, null);
        service.delete(1);
        assertEquals(List.of(2), service.list().stream().map(Task::id).toList());
        assertThrows(TaskNotFoundException.class, () -> service.delete(1));
    }

    @Test
    void naoExcluiTarefaQueOutrasDependemDelaEListaQuem() {
        add(1, 3, null);
        add(2, 3, null);
        add(3, 3, null);
        service.addDependency(2, 1);
        service.addDependency(3, 1);
        TaskHasDependentsException e = assertThrows(TaskHasDependentsException.class, () -> service.delete(1));
        assertEquals(List.of(2, 3), e.dependents());
        assertEquals(3, service.list().size());
    }

    @Test
    void excluirADependenteLiberaAExclusaoDaDependencia() {
        add(1, 3, null);
        add(2, 3, null);
        service.addDependency(2, 1);
        service.delete(2); // quem depende pode sair: leva as próprias dependências junto
        service.delete(1);
        assertEquals(List.of(), service.list());
    }

    @Test
    void excluirNaoDeixaDependenciaPendurada() {
        add(1, 3, null);
        add(2, 3, null);
        service.addDependency(2, 1);
        service.removeDependency(2, 1);
        service.delete(1);
        assertEquals(List.of(), service.dependencyInfo(2).dependsOn());
    }

    @Test
    void dependenciaAtualizaOUpdatedAt() {
        add(1, 3, null);
        add(2, 3, null);
        clock.advance(Duration.ofMinutes(3));
        service.addDependency(2, 1);
        assertEquals(T0.plus(Duration.ofMinutes(3)), service.view(2).updatedAt());
        assertEquals(T0, service.view(1).updatedAt());
    }

    // ---------- filas ----------

    @Test
    void pendentesPelaEstrategiaDeadlineUsamOPrazo() {
        add(1, 5, Duration.ofHours(10));
        add(2, 1, Duration.ofMinutes(10));
        add(3, 5, null);
        assertEquals(List.of(2, 1, 3), service.pendingIds(new DeadlinePriorityStrategy(), T0));
        assertEquals(List.of(1, 3, 2), service.pendingIds()); // básica: prioridade, depois ordem de cadastro
    }

    @Test
    void pendentesContextuaisColocamUrgentesNaFrente() {
        add(1, 5, Duration.ofHours(10));
        add(2, 1, Duration.ofMinutes(10));
        // null: relógio do serviço
        assertEquals(List.of(2, 1), service.pendingIds(new ContextualPriorityStrategy(), null));
        clock.advance(Duration.ofHours(20)); // pelo relógio do serviço, as duas já estão atrasadas: vale a prioridade
        assertEquals(List.of(1, 2), service.pendingIds(new ContextualPriorityStrategy(), null));
        assertEquals(List.of(2, 1), service.pendingIds(new ContextualPriorityStrategy(), T0)); // "agora" explícito vale
    }

    @Test
    void pendentesIgnoramBloqueadasFechadasMasNaoEmAndamento() {
        add(1, 1, null);
        add(2, 5, null);
        add(3, 4, null);
        add(4, 3, null);
        service.addDependency(2, 1);
        service.transition(3, TaskStatus.CANCELLED);
        service.transition(4, TaskStatus.IN_PROGRESS);
        assertEquals(List.of(4, 1), service.pendingIds());
    }

    @Test
    void urgentesSaoOsDaFilaComPrazoNaJanelaIncluindoAtrasadas() {
        add(1, 1, Duration.ofMinutes(10));
        add(2, 5, Duration.ofMinutes(20));
        add(3, 5, Duration.ofHours(5));
        add(4, 5, Duration.ofMinutes(-30)); // atrasada
        add(5, 5, null);
        assertEquals(List.of(4, 2, 1), service.urgentIds(T0, null));
        assertEquals(List.of(4, 2, 1), service.urgentIds(null, Duration.ofMinutes(30))); // null: relógio
        // urgentes: prioridade, depois prazo
        assertEquals(List.of(4, 2, 3, 1), service.urgentIds(T0, Duration.ofHours(6)));
        assertEquals(List.of(4), service.urgentIds(T0, Duration.ZERO));
    }

    @Test
    void urgentesNaoIncluemBloqueadasNemFechadas() {
        add(1, 1, Duration.ofMinutes(10));
        add(2, 5, Duration.ofMinutes(5));
        add(3, 5, Duration.ofMinutes(5));
        service.addDependency(2, 1); // 2 bloqueada
        service.transition(3, TaskStatus.COMPLETED);
        assertEquals(List.of(1), service.urgentIds(T0, null));
    }

    @Test
    void janelaNegativaEhRejeitada() {
        add(1, 1, Duration.ofMinutes(10));
        assertThrows(IllegalArgumentException.class, () -> service.urgentIds(T0, Duration.ofMinutes(-1)));
    }

    @Test
    void atrasadasIncluemBloqueadasMasNaoFechadasENaoTemPrazoNoFuturo() {
        add(1, 1, Duration.ofMinutes(-10));
        add(2, 5, Duration.ofMinutes(-60));
        add(3, 5, Duration.ofMinutes(-5));
        add(4, 5, Duration.ofMinutes(5));
        add(5, 5, null);
        add(6, 5, Duration.ofMinutes(0)); // vence agora: ainda não atrasada
        service.addDependency(2, 1); // 2 está bloqueada e continua atrasada
        service.transition(3, TaskStatus.COMPLETED);
        assertEquals(List.of(2, 1), service.overdueIds(T0));
        clock.advance(Duration.ofMinutes(1));
        assertEquals(List.of(2, 1, 6), service.overdueIds(null));
    }

    // ---------- repositório ----------

    @Test
    void estadoVemDoRepositorioNaoDoServico() {
        InMemoryTaskRepository shared = new InMemoryTaskRepository();
        TaskService a = new TaskService(shared, clock);
        TaskService b = new TaskService(shared, clock);
        a.add(t(1, 3));
        assertEquals(List.of(t(1, 3)), b.list());
        b.delete(1);
        assertEquals(List.of(), a.list());
    }

    @Test
    void relogioPadraoFunciona() {
        TaskService padrao = new TaskService();
        TaskView v = padrao.create(t(1, 3), null, null);
        assertFalse(v.createdAt().isAfter(Instant.now()));
    }

    @Test
    void construtorRecusaRepositorioOuRelogioNulos() {
        assertThrows(IllegalArgumentException.class, () -> new TaskService(null, clock));
        assertThrows(IllegalArgumentException.class, () -> new TaskService(new InMemoryTaskRepository(), null));
    }

    /** Ajuste de NTP ou outra instância com o relógio atrasado: a edição vale e updatedAt não volta no tempo. */
    @Test
    void relogioQueRecuaNaoImpedeAlteracoes() {
        add(1, 3, null);
        add(2, 3, null);
        clock.advance(Duration.ofSeconds(-5));
        assertEquals(T0, service.update(1, new TaskChanges("Novo", null, null, null)).updatedAt());
        service.addDependency(2, 1);
        service.removeDependency(2, 1);
        assertEquals(T0, service.view(2).updatedAt());
        assertEquals(T0, service.transition(1, TaskStatus.COMPLETED).completedAt());
    }
}
