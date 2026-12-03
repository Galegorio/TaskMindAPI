package com.taskmind.api.web;

import com.taskmind.api.domain.Task;
import com.taskmind.api.service.TaskChanges;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Optional;
import org.openapitools.jackson.nullable.JsonNullable;

/**
 * Corpo do PATCH /api/tasks/{id}. O estado se altera em {@code /status}. Cada campo tem três casos:
 *
 * <ul>
 *   <li>ausente do JSON: não muda;</li>
 *   <li>{@code null} explícito: apaga {@code description} ou {@code dueAt}; em {@code title} e {@code priority},
 *       que são obrigatórios, é recusado com 422;</li>
 *   <li>com valor: troca pelo valor.</li>
 * </ul>
 *
 * <p>{@link JsonNullable} é o que permite separar "ausente" ({@code undefined}) de "nulo": com {@code Optional} os
 * dois chegariam iguais.
 */
public record UpdateTaskRequest(
        JsonNullable<@Size(min = 1, max = Task.MAX_TITLE_LENGTH) String> title,
        JsonNullable<@Min(Task.MIN_PRIORITY) @Max(Task.MAX_PRIORITY) Integer> priority,
        JsonNullable<@Size(max = Task.MAX_DESCRIPTION_LENGTH) String> description,
        JsonNullable<Instant> dueAt) {

    /** @throws IllegalArgumentException {@code null} explícito em título ou prioridade (HTTP 422) */
    TaskChanges toChanges() {
        return new TaskChanges(required("title", title), required("priority", priority), clearable(description),
                clearable(dueAt));
    }

    /** Ausente: {@code null} (não muda). Nulo explícito: recusado. */
    private static <T> T required(String field, JsonNullable<T> value) {
        if (!isPresent(value)) {
            return null;
        }
        if (value.get() == null) {
            throw new IllegalArgumentException(field + ": não pode ser removido (é obrigatório)");
        }
        return value.get();
    }

    /** Ausente: {@code null} (não muda). Nulo explícito: {@code Optional.empty()} (apaga). Valor: o valor. */
    private static <T> Optional<T> clearable(JsonNullable<T> value) {
        return isPresent(value) ? Optional.ofNullable(value.get()) : null;
    }

    /** O componente fica {@code null} quando o record é criado à mão (testes) sem o campo; vale como ausente. */
    private static boolean isPresent(JsonNullable<?> value) {
        return value != null && value.isPresent();
    }
}
