package com.taskmind.api.web;

import com.taskmind.api.domain.Task;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Corpo do POST /api/tasks. {@code completed} é opcional (padrão: falso); {@code description} (até 2000
 * caracteres) e {@code dueAt} (prazo, ISO-8601) também.
 */
public record TaskRequest(
        @NotNull Integer id,
        @NotBlank @Size(max = Task.MAX_TITLE_LENGTH) String title,
        @NotNull @Min(Task.MIN_PRIORITY) @Max(Task.MAX_PRIORITY) Integer priority,
        Boolean completed,
        @Size(max = Task.MAX_DESCRIPTION_LENGTH) String description,
        Instant dueAt) {

    public Task toTask() {
        return new Task(id, title, priority, Boolean.TRUE.equals(completed));
    }
}
