package com.taskmind.api.domain.exception;

/**
 * Não existe tarefa com o ID informado. A camada web responde HTTP 404 com o ID em {@code taskId}, para o cliente
 * não precisar ler a mensagem.
 */
public class TaskNotFoundException extends DomainException {

    public static final String CODE = "TASK_NOT_FOUND";

    private final int taskId;

    public TaskNotFoundException(int taskId) {
        super(CODE, Kind.NOT_FOUND, "tarefa " + taskId + " não encontrada");
        this.taskId = taskId;
        addDetail("taskId", taskId);
    }

    public int taskId() {
        return taskId;
    }
}
