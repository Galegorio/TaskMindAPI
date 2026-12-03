package com.taskmind.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.repository.StoredTask;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TaskChangesTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant DUE = T0.plusSeconds(3600);

    private static final StoredTask ATUAL = new StoredTask(new Task(1, "título", 3, false), "desc", T0, T0, DUE,
            null, Set.of(2));

    @Test
    void camposNulosMantemOsValoresAtuais() {
        assertEquals(ATUAL, new TaskChanges(null, null, null, null).applyTo(ATUAL));
    }

    @Test
    void camposInformadosSubstituemEORestoFicaIgual() {
        StoredTask s = new TaskChanges("novo", 5, null, null).applyTo(ATUAL);
        assertEquals("novo", s.task().title());
        assertEquals(5, s.task().priority());
        assertEquals("desc", s.description());
        assertEquals(DUE, s.dueAt());
        assertEquals(Set.of(2), s.dependsOn());
        assertEquals(T0, s.updatedAt()); // quem decide o updatedAt é o serviço
    }

    @Test
    void naoMudaOEstado() {
        StoredTask concluida = ATUAL.withStatus(TaskStatus.COMPLETED, T0);
        StoredTask s = new TaskChanges(null, 1, null, null).applyTo(concluida);
        assertEquals(TaskStatus.COMPLETED, s.task().status());
        assertEquals(T0, s.completedAt());
    }

    @Test
    void valoresInvalidosSaoRecusadosPeloDominio() {
        assertThrows(IllegalArgumentException.class, () -> new TaskChanges(" ", null, null, null).applyTo(ATUAL));
        assertThrows(IllegalArgumentException.class, () -> new TaskChanges(null, 9, null, null).applyTo(ATUAL));
    }
}
