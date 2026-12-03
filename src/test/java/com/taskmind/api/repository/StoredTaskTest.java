package com.taskmind.api.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StoredTaskTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    private static final Task PENDENTE = new Task(1, "t", 3, false);
    private static final Task CONCLUIDA = new Task(1, "t", 3, true);

    private static StoredTask pendente() {
        return new StoredTask(PENDENTE, null, T0, T0, null, null, Set.of());
    }

    @Test
    void camposObrigatoriosTemMensagemPropria() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new StoredTask(PENDENTE, null, null, T0, null, null, Set.of()));
        assertEquals("createdAt é obrigatório", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> new StoredTask(null, null, T0, T0, null, null, Set.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new StoredTask(PENDENTE, null, T0, null, null, null, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new StoredTask(PENDENTE, null, T0, T0, null, null, null));
    }

    @Test
    void completedAtExisteSeESoSeConcluida() {
        assertThrows(IllegalArgumentException.class,
                () -> new StoredTask(CONCLUIDA, null, T0, T0, null, null, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new StoredTask(PENDENTE, null, T0, T0, null, T0, Set.of()));
        assertEquals(T0, new StoredTask(CONCLUIDA, null, T0, T0, null, T0, Set.of()).completedAt());
    }

    @Test
    void withStatusAjustaCompletedAtEUpdatedAtNumPassoSo() {
        StoredTask concluida = pendente().withStatus(TaskStatus.COMPLETED, T1);
        assertEquals(TaskStatus.COMPLETED, concluida.task().status());
        assertTrue(concluida.task().completed());
        assertEquals(T1, concluida.completedAt());
        assertEquals(T1, concluida.updatedAt());

        StoredTask reaberta = concluida.withStatus(TaskStatus.PENDING, T1.plusSeconds(1));
        assertNull(reaberta.completedAt());
        assertEquals(T1.plusSeconds(1), reaberta.updatedAt());
    }

    @Test
    void updatedAtNaoPodeSerAnteriorACreatedAt() {
        assertThrows(IllegalArgumentException.class,
                () -> new StoredTask(PENDENTE, null, T1, T0, null, null, Set.of()));
    }

    @Test
    void dependsOnRecusaNulosEAPropriaTarefaEGuardaCopiaImutavelNaOrdem() {
        assertThrows(IllegalArgumentException.class,
                () -> pendente().withDependsOn(new HashSet<>(Arrays.asList(2, null))));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> pendente().withDependsOn(Set.of(1)));
        assertTrue(e.getMessage().contains("si mesma"), e.getMessage());

        Set<Integer> original = new java.util.LinkedHashSet<>(List.of(5, 3, 4));
        StoredTask s = pendente().withDependsOn(original);
        original.add(9);
        assertEquals(List.of(5, 3, 4), List.copyOf(s.dependsOn()));
        assertThrows(UnsupportedOperationException.class, () -> s.dependsOn().add(7));
    }

    @Test
    void descricaoAteOLimite() {
        String noLimite = "d".repeat(Task.MAX_DESCRIPTION_LENGTH);
        assertEquals(noLimite, pendente().withDetails(noLimite, null).description());
        assertThrows(IllegalArgumentException.class, () -> pendente().withDetails(noLimite + "d", null));
    }
}
