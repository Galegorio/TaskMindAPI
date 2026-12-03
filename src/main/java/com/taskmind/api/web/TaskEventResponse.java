package com.taskmind.api.web;

import com.taskmind.api.repository.TaskEvent;
import java.time.Instant;

/**
 * Entrada do histórico como a API a devolve.
 *
 * @param at       quando ocorreu
 * @param type     CREATED, CHANGED ou DELETED
 * @param field    campo que mudou (só em CHANGED)
 * @param oldValue valor anterior; nulo em título e descrição, cujos textos não são guardados
 * @param newValue valor novo; idem
 */
public record TaskEventResponse(Instant at, TaskEvent.Type type, String field, String oldValue, String newValue) {

    static TaskEventResponse from(TaskEvent e) {
        return new TaskEventResponse(e.at(), e.type(), e.field(), e.oldValue(), e.newValue());
    }
}
