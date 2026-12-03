package com.taskmind.api.repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Uma entrada do histórico de uma tarefa. Para {@link Type#CHANGED}, {@code field} diz o que mudou; título e descrição
 * ficam sem os valores, para o histórico não guardar texto que o usuário apagou.
 */
public record TaskEvent(int taskId, Instant at, Type type, String field, String oldValue, String newValue) {

    /** Natureza da entrada. Os nomes fazem parte do contrato da API. */
    public enum Type { CREATED, CHANGED, DELETED }

    public static TaskEvent created(StoredTask task) {
        return new TaskEvent(task.task().id(), task.createdAt(), Type.CREATED, null, null, null);
    }

    public static TaskEvent deleted(int taskId, Instant at) {
        return new TaskEvent(taskId, at, Type.DELETED, null, null, null);
    }

    /** Uma entrada por campo que mudou de {@code before} para {@code after}, no instante de {@code after}. */
    public static List<TaskEvent> between(StoredTask before, StoredTask after) {
        List<TaskEvent> events = new ArrayList<>();
        addText(events, after, "title", before.task().title(), after.task().title());
        addText(events, after, "description", before.description(), after.description());
        addValue(events, after, "priority", before.task().priority(), after.task().priority());
        addValue(events, after, "status", before.task().status(), after.task().status());
        addValue(events, after, "dueAt", before.dueAt(), after.dueAt());
        addValue(events, after, "dependsOn", before.dependsOn(), after.dependsOn());
        return List.copyOf(events);
    }

    private static void addText(List<TaskEvent> events, StoredTask after, String field, String from, String to) {
        if (!Objects.equals(from, to)) {
            events.add(new TaskEvent(after.task().id(), after.updatedAt(), Type.CHANGED, field, null, null));
        }
    }

    private static void addValue(List<TaskEvent> events, StoredTask after, String field, Object from, Object to) {
        if (!Objects.equals(from, to)) {
            events.add(new TaskEvent(after.task().id(), after.updatedAt(), Type.CHANGED, field,
                    Objects.toString(from, null), Objects.toString(to, null)));
        }
    }
}
