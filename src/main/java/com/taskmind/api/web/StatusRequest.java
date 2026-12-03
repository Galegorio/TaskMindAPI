package com.taskmind.api.web;

import com.taskmind.api.domain.enums.TaskStatus;
import jakarta.validation.constraints.NotNull;

/** Corpo do PATCH /api/tasks/{id}/status. Valores: PENDING, IN_PROGRESS, COMPLETED, CANCELLED (BLOCKED é derivado). */
public record StatusRequest(@NotNull TaskStatus status) {
}
