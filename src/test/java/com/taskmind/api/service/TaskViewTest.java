package com.taskmind.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.repository.StoredTask;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TaskViewTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final StoredTask ABERTA =
            new StoredTask(new Task(1, "t", 3, false), "desc", T0, T0.plusSeconds(5), T0.plusSeconds(60), null,
                    Set.of(2));

    @Test
    void acessoresRepassamORegistroGravado() {
        TaskView v = new TaskView(ABERTA, true);
        assertEquals(ABERTA.task(), v.task());
        assertEquals("desc", v.description());
        assertEquals(T0, v.createdAt());
        assertEquals(T0.plusSeconds(5), v.updatedAt());
        assertEquals(T0.plusSeconds(60), v.dueAt());
        assertEquals(null, v.completedAt());
        assertTrue(v.blocked());
    }

    @Test
    void tarefaFechadaNaoPodeEstarBloqueada() {
        StoredTask concluida = ABERTA.withStatus(TaskStatus.COMPLETED, T0.plusSeconds(10));
        StoredTask cancelada = ABERTA.withStatus(TaskStatus.CANCELLED, T0.plusSeconds(10));
        assertThrows(IllegalArgumentException.class, () -> new TaskView(concluida, true));
        assertThrows(IllegalArgumentException.class, () -> new TaskView(cancelada, true));
        assertEquals(false, new TaskView(concluida, false).blocked());
    }

    @Test
    void registroNuloERecusado() {
        assertThrows(IllegalArgumentException.class, () -> new TaskView(null, false));
    }
}
