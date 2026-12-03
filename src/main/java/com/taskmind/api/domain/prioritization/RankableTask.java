package com.taskmind.api.domain.prioritization;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import java.time.Instant;

/**
 * Visão mínima de uma tarefa para efeito de priorização. Serve tanto para tarefas persistidas quanto para as
 * coleções enviadas ao endpoint de ranking sem persistência.
 *
 * @param id        identificador em texto (UUID, id externo, etc.); usado como desempate final
 * @param priority  de {@link Task#MIN_PRIORITY} (menor) a {@link Task#MAX_PRIORITY} (maior), a mesma escala de
 *                  {@link Task}
 * @param status    estado gravado; se vier {@link TaskStatus#BLOCKED}, a tarefa é tratada como bloqueada
 * @param createdAt instante de criação
 * @param dueAt     prazo, ou {@code null} se não houver (prazo indefinido, nunca urgente)
 * @param blocked   se há dependências pendentes (derivado do grafo)
 */
public record RankableTask(String id, int priority, TaskStatus status, Instant createdAt, Instant dueAt,
                           boolean blocked) {

    public RankableTask {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id não pode ser vazio");
        }
        Task.requirePriority(priority);
        if (status == null) {
            throw new IllegalArgumentException("status não pode ser nulo");
        }
        if (createdAt == null) {
            throw new IllegalArgumentException("createdAt não pode ser nulo");
        }
    }

    /** Pode entrar na fila: não está concluída, cancelada nem bloqueada. */
    public boolean isEligible() {
        return !status.isClosed() && status != TaskStatus.BLOCKED && !blocked;
    }
}
