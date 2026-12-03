package com.taskmind.api.web;

import jakarta.validation.constraints.NotNull;

/** Corpo do POST /api/tasks/{id}/dependencies: a tarefa passa a depender de {@code dependsOn}. */
public record DependencyRequest(@NotNull Integer dependsOn) {
}
