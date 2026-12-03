package com.taskmind.api.domain.exception;

/**
 * Já existe uma tarefa com o mesmo ID. A camada web responde HTTP 409 com o ID em {@code taskId}, para o cliente
 * não precisar ler a mensagem.
 */
public class DuplicateTaskException extends DomainException {

    public static final String CODE = "DUPLICATE_TASK";

    private final int taskId;

    public DuplicateTaskException(int taskId) {
        super(CODE, Kind.CONFLICT, "já existe uma tarefa com id " + taskId);
        this.taskId = taskId;
        addDetail("taskId", taskId);
    }

    public int taskId() {
        return taskId;
    }
}
