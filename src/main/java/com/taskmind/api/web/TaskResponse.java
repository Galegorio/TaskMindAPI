package com.taskmind.api.web;

import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.service.TaskView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * Tarefa como a API a devolve. {@code completed} é obsoleto: derivado de {@code status} (a única fonte de verdade) e
 * mantido só por compatibilidade; sai do contrato no {@code /api/v1}. {@code blocked} é derivado das dependências:
 * a tarefa está aberta e tem dependência pendente.
 */
public record TaskResponse(
        int id,
        String title,
        int priority,
        @Schema(deprecated = true, description = "Obsoleto: use status == COMPLETED. Sai no /api/v1.")
        boolean completed,
        TaskStatus status,
        boolean blocked,
        String description,
        Instant createdAt,
        Instant updatedAt,
        Instant dueAt,
        Instant completedAt) {

    static TaskResponse from(TaskView v) {
        return new TaskResponse(v.task().id(), v.task().title(), v.task().priority(), v.task().completed(),
                v.task().status(), v.blocked(), v.description(), v.createdAt(), v.updatedAt(), v.dueAt(),
                v.completedAt());
    }
}
