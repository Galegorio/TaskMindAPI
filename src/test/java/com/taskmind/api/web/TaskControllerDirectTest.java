package com.taskmind.api.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.CircularDependencyException;
import com.taskmind.api.domain.exception.InvalidTaskTransitionException;
import com.taskmind.api.service.TaskService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import org.junit.jupiter.api.Test;

/** Chama o controller direto (sem Spring) para validar a ligação com o serviço e o mapeamento dos DTOs. */
class TaskControllerDirectTest {

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");

    private final TaskService service = new TaskService();
    private final TaskController controller = new TaskController(service);

    private TaskResponse create(int id, int priority) {
        return controller.create(new TaskRequest(id, "Tarefa " + id, priority, null, null, null));
    }

    @Test
    void criaEConsultaPorId() {
        TaskResponse created = create(1, 3);
        assertEquals(TaskStatus.PENDING, created.status());
        assertEquals(created, controller.get(1));
    }

    @Test
    void completedTrueNaCriacaoViraConcluida() {
        TaskResponse t = controller.create(new TaskRequest(5, "x", 2, true, null, null));
        assertEquals(TaskStatus.COMPLETED, t.status());
    }

    @Test
    void mudaEstadoPeloEndpoint() {
        create(1, 3);
        TaskResponse t = controller.changeStatus(1, new StatusRequest(TaskStatus.IN_PROGRESS), null);
        assertEquals(TaskStatus.IN_PROGRESS, t.status());
        assertThrows(InvalidTaskTransitionException.class,
                () -> controller.changeStatus(1, new StatusRequest(TaskStatus.BLOCKED), null));
    }

    @Test
    void dependenciasEndToEndNoController() {
        create(1, 1);
        create(2, 5);
        DependencyResponse info = controller.addDependency(2, new DependencyRequest(1));
        assertEquals(new DependencyResponse(2, List.of(1), List.of(1), true), info);
        assertEquals(info, controller.dependencies(2));
        assertEquals(List.of(1), controller.pending(null, null, null));
        assertThrows(InvalidTaskTransitionException.class,
                () -> controller.changeStatus(2, new StatusRequest(TaskStatus.COMPLETED), null));
        controller.changeStatus(1, new StatusRequest(TaskStatus.COMPLETED), null);
        assertEquals(List.of(2), controller.pending(null, null, null));
        assertThrows(CircularDependencyException.class, () -> controller.addDependency(1, new DependencyRequest(2)));
        controller.removeDependency(2, 1);
        assertEquals(new DependencyResponse(2, List.of(), List.of(), false), controller.dependencies(2));
    }

    @Test
    void respostaTraDetalhesEBloqueio() {
        TaskResponse r = controller.create(new TaskRequest(1, "x", 3, null, "desc", NOW));
        assertEquals("desc", r.description());
        assertEquals(NOW, r.dueAt());
        assertEquals(false, r.blocked());
        assertEquals(null, r.completedAt());
        create(2, 1);
        controller.addDependency(2, new DependencyRequest(1));
        assertEquals(true, controller.get(2).blocked());
        assertEquals(2, controller.list(null, null, null, null, null).getBody().size());
    }

    @Test
    void atualizaEExcluiPeloController() {
        create(1, 3);
        create(2, 3);
        TaskResponse u = controller.update(1,
                new UpdateTaskRequest(JsonNullable.of("Outro"), JsonNullable.of(5), null, null), null);
        assertEquals("Outro", u.title());
        assertEquals(5, u.priority());
        controller.addDependency(2, new DependencyRequest(1));
        assertThrows(com.taskmind.api.domain.exception.TaskHasDependentsException.class,
                () -> controller.delete(1, null));
        controller.delete(2, null);
        controller.delete(1, null);
        assertEquals(List.of(), controller.list(null, null, null, null, null).getBody());
    }

    @Test
    void pendingAceitaEstrategiaEInstante() {
        controller.create(new TaskRequest(1, "a", 5, null, null, Instant.parse("2026-12-02T20:00:00Z")));
        controller.create(new TaskRequest(2, "b", 1, null, null, Instant.parse("2026-12-02T12:10:00Z")));
        assertEquals(List.of(1, 2), controller.pending(null, null, null));
        assertEquals(List.of(2, 1), controller.pending(RankStrategy.DEADLINE, null, null));
        assertEquals(List.of(2, 1), controller.pending(RankStrategy.CONTEXTUAL, NOW, null));
        assertEquals(List.of(1, 2), controller.pending(RankStrategy.CONTEXTUAL, NOW, BigDecimal.ONE));
    }

    @Test
    void urgentEOverdueUsamOInstanteInformado() {
        controller.create(new TaskRequest(1, "a", 5, null, null, Instant.parse("2026-12-02T12:10:00Z")));
        controller.create(new TaskRequest(2, "b", 1, null, null, Instant.parse("2026-12-02T11:00:00Z")));
        controller.create(new TaskRequest(3, "c", 1, null, null, null));
        assertEquals(List.of(1, 2), controller.urgent(NOW, null)); // as duas urgentes: prioridade decide
        assertEquals(List.of(2), controller.urgent(NOW, BigDecimal.ZERO));
        assertEquals(List.of(2), controller.overdue(NOW));
        assertEquals(List.of(2, 1), controller.overdue(Instant.parse("2026-12-02T13:00:00Z")));
    }
}
