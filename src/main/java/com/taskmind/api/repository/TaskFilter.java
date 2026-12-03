package com.taskmind.api.repository;

import com.taskmind.api.domain.enums.TaskStatus;
import java.time.Instant;

/**
 * Filtro da listagem; componente nulo não filtra.
 *
 * @param status    estado gravado ({@code BLOCKED} é derivado e não pode ser filtrado)
 * @param priority  prioridade exata
 * @param dueBefore só tarefas com prazo anterior a este instante
 */
public record TaskFilter(TaskStatus status, Integer priority, Instant dueBefore) {

    public TaskFilter {
        if (status != null && !status.isPersistable()) {
            throw new IllegalArgumentException("status: " + status + " é derivado e não pode ser usado como filtro");
        }
        if (dueBefore != null) {
            StoredTask.requireInRange("dueBefore", dueBefore); // fora da faixa, o banco recusa a consulta
        }
    }

    public boolean matches(StoredTask s) {
        return (status == null || s.task().status() == status)
                && (priority == null || s.task().priority() == priority)
                && (dueBefore == null || s.dueAt() != null && s.dueAt().isBefore(dueBefore));
    }
}
