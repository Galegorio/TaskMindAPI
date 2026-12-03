package com.taskmind.api.domain.exception;

/**
 * A tarefa não está mais na versão que o cliente informou ({@code If-Match}). A camada web responde HTTP 412: releia a
 * tarefa e decida de novo.
 */
public class TaskChangedException extends DomainException {

    public static final String CODE = "TASK_CHANGED";

    public TaskChangedException(int taskId) {
        super(CODE, Kind.OUTDATED, "a tarefa " + taskId + " mudou desde que foi lida; releia e tente de novo");
        addDetail("taskId", taskId);
    }
}
