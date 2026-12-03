package com.taskmind.api.domain.exception;

/**
 * A relação de dependência que se tentou remover não existe: {@code taskId} não depende de {@code dependencyId}.
 * A camada web responde HTTP 404 com os dois IDs em campos próprios, para o cliente não precisar ler a mensagem.
 */
public class DependencyNotFoundException extends DomainException {

    public static final String CODE = "DEPENDENCY_NOT_FOUND";

    private final int taskId;
    private final int dependencyId;

    public DependencyNotFoundException(int taskId, int dependencyId) {
        super(CODE, Kind.NOT_FOUND, "a tarefa " + taskId + " não depende da tarefa " + dependencyId);
        this.taskId = taskId;
        this.dependencyId = dependencyId;
        addDetail("taskId", taskId);
        addDetail("dependencyId", dependencyId);
    }

    public int taskId() {
        return taskId;
    }

    public int dependencyId() {
        return dependencyId;
    }
}
