package com.taskmind.api.web;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.prioritization.RankableTask;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Tarefa enviada ao ranking. {@code status} (padrão PENDING), {@code dueAt} e {@code blocked} (padrão falso) são
 * opcionais.
 */
public record RankItem(
        @NotBlank @Size(max = RankItem.MAX_ID_LENGTH) String id,
        @NotNull @Min(Task.MIN_PRIORITY) @Max(Task.MAX_PRIORITY) Integer priority,
        TaskStatus status,
        @NotNull Instant createdAt,
        Instant dueAt,
        Boolean blocked) {

    /** Tamanho máximo do id: cabe qualquer identificador razoável (UUID, chave composta) e barra corpos abusivos. */
    public static final int MAX_ID_LENGTH = 100;

    RankableTask toRankable() {
        return new RankableTask(id, priority, status == null ? TaskStatus.PENDING : status, createdAt, dueAt,
                Boolean.TRUE.equals(blocked));
    }
}
