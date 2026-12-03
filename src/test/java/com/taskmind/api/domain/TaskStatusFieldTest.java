package com.taskmind.api.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.enums.TaskStatus;
import org.junit.jupiter.api.Test;

class TaskStatusFieldTest {

    @Test
    void construtorAntigoMapeiaCompletedParaStatus() {
        assertEquals(TaskStatus.PENDING, new Task(1, "a", 3, false).status());
        assertEquals(TaskStatus.COMPLETED, new Task(1, "a", 3, true).status());
    }

    @Test
    void completedEDerivadoDoStatus() {
        assertTrue(new Task(1, "a", 3, TaskStatus.COMPLETED).completed());
        assertFalse(new Task(1, "a", 3, TaskStatus.CANCELLED).completed());
        assertFalse(new Task(1, "a", 3, TaskStatus.IN_PROGRESS).completed());
    }

    @Test
    void statusNuloEBlockedSaoRejeitados() {
        assertThrows(IllegalArgumentException.class, () -> new Task(1, "a", 3, null));
        assertThrows(IllegalArgumentException.class, () -> new Task(1, "a", 3, TaskStatus.BLOCKED));
    }

    @Test
    void withStatusAtualizaCompletedEMantemOsDemaisCampos() {
        Task original = new Task(7, "x", 4, false);
        Task done = original.withStatus(TaskStatus.COMPLETED);
        assertTrue(done.completed());
        assertEquals(TaskStatus.COMPLETED, done.status());
        assertEquals(7, done.id());
        assertEquals("x", done.title());
        assertEquals(4, done.priority());
        Task reopened = done.withStatus(TaskStatus.PENDING);
        assertFalse(reopened.completed());
        assertEquals(original, reopened);
        assertThrows(IllegalArgumentException.class, () -> original.withStatus(TaskStatus.BLOCKED));
    }

    @Test
    void canceladaNaoApareceNaFilaDePendentes() {
        java.util.List<Task> tasks = java.util.List.of(new Task(1, "a", 5, TaskStatus.CANCELLED),
                new Task(2, "b", 1, false), new Task(3, "c", 3, TaskStatus.IN_PROGRESS),
                new Task(4, "d", 4, true));
        assertEquals(java.util.List.of(3, 2), PendingTasks.ids(tasks));
    }
}
