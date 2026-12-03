package com.taskmind.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.CircularDependencyException;
import com.taskmind.api.domain.exception.DependencyNotFoundException;
import com.taskmind.api.domain.exception.InvalidDependencyException;
import com.taskmind.api.domain.exception.InvalidTaskTransitionException;
import com.taskmind.api.domain.exception.TaskNotFoundException;
import java.util.List;
import org.junit.jupiter.api.Test;

class TaskServiceLifecycleTest {

    private static Task t(int id, int priority) {
        return new Task(id, "Tarefa " + id, priority, false);
    }

    private static TaskService withTasks(int... idsAndPriorities) {
        TaskService s = new TaskService();
        for (int i = 0; i < idsAndPriorities.length; i += 2) {
            s.add(t(idsAndPriorities[i], idsAndPriorities[i + 1]));
        }
        return s;
    }

    // ---------- estados ----------

    @Test
    void getDevolveATarefaEOrdemDeCadastroSobreviveAMudancaDeEstado() {
        TaskService s = withTasks(2, 1, 1, 5, 3, 2);
        assertEquals(t(1, 5), s.get(1));
        s.changeStatus(1, TaskStatus.IN_PROGRESS);
        assertEquals(List.of(2, 1, 3), s.list().stream().map(Task::id).toList());
    }

    @Test
    void getEChangeStatusDeIdInexistenteLevantamNaoEncontrada() {
        TaskService s = new TaskService();
        assertThrows(TaskNotFoundException.class, () -> s.get(1));
        assertThrows(TaskNotFoundException.class, () -> s.changeStatus(1, TaskStatus.COMPLETED));
    }

    @Test
    void fluxoCompletoPendenteEmAndamentoConcluidaReaberta() {
        TaskService s = withTasks(1, 3);
        assertEquals(TaskStatus.IN_PROGRESS, s.changeStatus(1, TaskStatus.IN_PROGRESS).status());
        Task done = s.changeStatus(1, TaskStatus.COMPLETED);
        assertTrue(done.completed());
        assertEquals(List.of(), s.pendingIds());
        Task reopened = s.changeStatus(1, TaskStatus.PENDING);
        assertFalse(reopened.completed());
        assertEquals(List.of(1), s.pendingIds());
    }

    @Test
    void transicaoInvalidaLevantaEMantemOEstado() {
        TaskService s = withTasks(1, 3);
        s.changeStatus(1, TaskStatus.COMPLETED);
        assertThrows(InvalidTaskTransitionException.class, () -> s.changeStatus(1, TaskStatus.IN_PROGRESS));
        assertEquals(TaskStatus.COMPLETED, s.get(1).status());
        assertThrows(InvalidTaskTransitionException.class, () -> s.changeStatus(1, TaskStatus.BLOCKED));
        assertEquals(TaskStatus.COMPLETED, s.get(1).status());
    }

    @Test
    void canceladaEFinalENaoApareceNaFila() {
        TaskService s = withTasks(1, 3, 2, 1);
        s.changeStatus(1, TaskStatus.CANCELLED);
        assertEquals(List.of(2), s.pendingIds());
        assertThrows(InvalidTaskTransitionException.class, () -> s.changeStatus(1, TaskStatus.PENDING));
    }

    @Test
    void emAndamentoContinuaNaFila() {
        TaskService s = withTasks(1, 3, 2, 5);
        s.changeStatus(1, TaskStatus.IN_PROGRESS);
        assertEquals(List.of(2, 1), s.pendingIds());
    }

    // ---------- dependências ----------

    @Test
    void dependenciaBloqueiaERetiraDaFilaAteAConclusao() {
        TaskService s = withTasks(1, 1, 2, 5);
        DependencyInfo info = s.addDependency(2, 1);
        assertEquals(new DependencyInfo(2, List.of(1), List.of(1), true), info);
        assertEquals(List.of(1), s.pendingIds()); // 2 tem prioridade maior, mas está bloqueada

        s.changeStatus(1, TaskStatus.COMPLETED);
        assertEquals(new DependencyInfo(2, List.of(1), List.of(), false), s.dependencyInfo(2));
        assertEquals(List.of(2), s.pendingIds());
    }

    @Test
    void naoPodeIniciarNemConcluirTarefaBloqueadaMasPodeCancelar() {
        TaskService s = withTasks(1, 1, 2, 5);
        s.addDependency(2, 1);
        assertThrows(InvalidTaskTransitionException.class, () -> s.changeStatus(2, TaskStatus.IN_PROGRESS));
        assertThrows(InvalidTaskTransitionException.class, () -> s.changeStatus(2, TaskStatus.COMPLETED));
        assertEquals(TaskStatus.PENDING, s.get(2).status());
        assertEquals(TaskStatus.CANCELLED, s.changeStatus(2, TaskStatus.CANCELLED).status());
    }

    @Test
    void liberacaoSoOcorreQuandoTodasAsDependenciasConcluem() {
        TaskService s = withTasks(1, 1, 2, 1, 3, 5);
        s.addDependency(3, 1);
        s.addDependency(3, 2);
        s.changeStatus(1, TaskStatus.COMPLETED);
        assertEquals(new DependencyInfo(3, List.of(1, 2), List.of(2), true), s.dependencyInfo(3));
        assertEquals(List.of(2), s.pendingIds());
        s.changeStatus(2, TaskStatus.COMPLETED);
        assertEquals(List.of(3), s.pendingIds());
    }

    @Test
    void reabrirUmaDependenciaConcluidaBloqueiaOsDependentesDeNovo() {
        TaskService s = withTasks(1, 1, 2, 5);
        s.addDependency(2, 1);
        s.changeStatus(1, TaskStatus.COMPLETED);
        assertEquals(List.of(2), s.pendingIds());
        s.changeStatus(1, TaskStatus.PENDING);
        assertEquals(List.of(1), s.pendingIds());
        assertTrue(s.dependencyInfo(2).blocked());
    }

    // ---------- invariante: tarefa concluída nunca tem pré-requisito em aberto ----------

    @Test
    void reabrirComDependenteConcluidaERecusadoEListaAsDependentes() {
        TaskService s = withTasks(1, 1, 2, 5, 3, 4);
        s.addDependency(2, 1);
        s.addDependency(3, 1);
        s.changeStatus(1, TaskStatus.COMPLETED);
        s.changeStatus(2, TaskStatus.COMPLETED);
        InvalidTaskTransitionException e = assertThrows(InvalidTaskTransitionException.class,
                () -> s.changeStatus(1, TaskStatus.PENDING));
        assertEquals(InvalidTaskTransitionException.Reason.COMPLETED_DEPENDENTS, e.reason());
        assertEquals(List.of(2), e.details().get("dependents")); // 3 está aberta: não impede
        assertEquals(TaskStatus.COMPLETED, s.get(1).status());
        // de cima para baixo: reabre a dependente, depois a dependência
        s.changeStatus(2, TaskStatus.PENDING);
        assertEquals(TaskStatus.PENDING, s.changeStatus(1, TaskStatus.PENDING).status());
    }

    @Test
    void dependenteCanceladaNaoImpedeReabrir() {
        TaskService s = withTasks(1, 1, 2, 5);
        s.addDependency(2, 1);
        s.changeStatus(1, TaskStatus.COMPLETED);
        s.changeStatus(2, TaskStatus.CANCELLED);
        assertEquals(TaskStatus.PENDING, s.changeStatus(1, TaskStatus.PENDING).status());
    }

    @Test
    void tarefaEncerradaNaoGanhaDependencia() {
        TaskService s = withTasks(1, 1, 2, 5, 3, 3);
        s.changeStatus(1, TaskStatus.COMPLETED);
        s.changeStatus(3, TaskStatus.CANCELLED);
        for (int encerrada : new int[] {1, 3}) {
            InvalidDependencyException e = assertThrows(InvalidDependencyException.class,
                    () -> s.addDependency(encerrada, 2));
            assertEquals(InvalidDependencyException.Reason.CLOSED_TASK, e.reason());
            assertEquals(com.taskmind.api.domain.exception.DomainException.Kind.CONFLICT, e.kind());
            assertEquals(List.of(), s.dependencyInfo(encerrada).dependsOn());
        }
        // depender DE uma tarefa concluída continua permitido (o pré-requisito já está cumprido)
        assertFalse(s.addDependency(2, 1).blocked());
    }

    @Test
    void dependenciaCanceladaContinuaBloqueando() {
        TaskService s = withTasks(1, 1, 2, 5);
        s.addDependency(2, 1);
        s.changeStatus(1, TaskStatus.CANCELLED);
        assertEquals(List.of(), s.pendingIds());
        assertTrue(s.dependencyInfo(2).blocked());
        s.removeDependency(2, 1); // saída: remover a dependência
        assertEquals(List.of(2), s.pendingIds());
    }

    @Test
    void tarefaConcluidaOuCanceladaNaoContaComoBloqueada() {
        TaskService s = withTasks(1, 1, 2, 5, 3, 5);
        s.addDependency(2, 1);
        s.addDependency(3, 1);
        s.changeStatus(3, TaskStatus.CANCELLED);
        assertFalse(s.dependencyInfo(3).blocked());
        assertEquals(List.of(1), s.dependencyInfo(2).pending());
    }

    @Test
    void cicloEhRejeitadoComOCaminhoEOEstadoNaoMuda() {
        TaskService s = withTasks(1, 1, 2, 1, 3, 1);
        s.addDependency(2, 1);
        s.addDependency(3, 2);
        CircularDependencyException e = assertThrows(CircularDependencyException.class, () -> s.addDependency(1, 3));
        assertEquals(List.of("1", "3", "2", "1"), e.cycle());
        assertEquals(List.of(), s.dependencyInfo(1).dependsOn());
    }

    @Test
    void autodependenciaDuplicataEInexistenteSaoRejeitadas() {
        TaskService s = withTasks(1, 1, 2, 1);
        s.addDependency(2, 1);
        assertEquals(InvalidDependencyException.Reason.SELF_DEPENDENCY,
                assertThrows(InvalidDependencyException.class, () -> s.addDependency(1, 1)).reason());
        assertEquals(InvalidDependencyException.Reason.DUPLICATE,
                assertThrows(InvalidDependencyException.class, () -> s.addDependency(2, 1)).reason());
        assertEquals(InvalidDependencyException.Reason.UNKNOWN_DEPENDENCY,
                assertThrows(InvalidDependencyException.class, () -> s.addDependency(2, 99)).reason());
        assertEquals(List.of(1), s.dependencyInfo(2).dependsOn());
    }

    @Test
    void dependenciaDeTarefaInexistenteLevantaNaoEncontrada() {
        TaskService s = withTasks(1, 1);
        assertThrows(TaskNotFoundException.class, () -> s.addDependency(99, 1));
        assertThrows(TaskNotFoundException.class, () -> s.dependencyInfo(99));
        assertThrows(TaskNotFoundException.class, () -> s.removeDependency(99, 1));
    }

    @Test
    void removerDependenciaLiberaEDependenciaInexistenteLevantaErro() {
        TaskService s = withTasks(1, 1, 2, 5);
        s.addDependency(2, 1);
        assertEquals(new DependencyInfo(2, List.of(), List.of(), false), s.removeDependency(2, 1));
        assertEquals(List.of(2, 1), s.pendingIds());
        assertThrows(DependencyNotFoundException.class, () -> s.removeDependency(2, 1));
    }
}
