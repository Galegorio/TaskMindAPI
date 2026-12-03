package com.taskmind.api.domain.exception;

import com.taskmind.api.domain.enums.TaskStatus;

/**
 * Dependência inválida. A camada web responde com o motivo em {@code reason} e, quando houver, os IDs em
 * {@code taskId} e {@code dependencyId}: o cliente decide o que fazer sem ler a mensagem. O status é 422 (pedido
 * inválido em si), exceto {@link Reason#CLOSED_TASK}, que é 409 (conflito com o estado atual da tarefa).
 *
 * <p>Criada pelas fábricas estáticas, uma por motivo, para que motivo, IDs e mensagem sempre combinem.
 */
public class InvalidDependencyException extends DomainException {

    public static final String CODE = "INVALID_DEPENDENCY";

    /** Por que a dependência foi recusada. Os nomes fazem parte do contrato da API. */
    public enum Reason {
        /** A tarefa apontaria para si mesma. */
        SELF_DEPENDENCY,
        /** A dependência já existe (ou foi declarada duas vezes). */
        DUPLICATE,
        /** A tarefa que receberia a dependência não existe. */
        UNKNOWN_TASK,
        /** A tarefa de que se quer depender não existe. */
        UNKNOWN_DEPENDENCY,
        /** Algum ID ou lista veio nulo (erro de quem chama o domínio). */
        NULL_VALUE,
        /**
         * A tarefa já está concluída ou cancelada: ganhar um pré-requisito agora deixaria uma tarefa encerrada com
         * dependência em aberto. Reabra a tarefa antes. Responde 409.
         */
        CLOSED_TASK
    }

    private final Reason reason;

    private InvalidDependencyException(Reason reason, Object taskId, Object dependencyId, String message) {
        super(CODE, reason == Reason.CLOSED_TASK ? Kind.CONFLICT : Kind.INVALID, message);
        this.reason = reason;
        addDetail("reason", reason);
        if (taskId != null) {
            addDetail("taskId", taskId);
        }
        if (dependencyId != null) {
            addDetail("dependencyId", dependencyId);
        }
    }

    public Reason reason() {
        return reason;
    }

    public static InvalidDependencyException selfDependency(Object taskId) {
        return new InvalidDependencyException(Reason.SELF_DEPENDENCY, taskId, null,
                taskId + " não pode depender de si mesma");
    }

    /** {@code taskId} já depende de {@code dependencyId}. */
    public static InvalidDependencyException alreadyDependsOn(Object taskId, Object dependencyId) {
        return new InvalidDependencyException(Reason.DUPLICATE, taskId, dependencyId,
                taskId + " já depende de " + dependencyId);
    }

    /** A mesma dependência aparece duas vezes na lista de {@code taskId}. */
    public static InvalidDependencyException declaredTwice(Object taskId, Object dependencyId) {
        return new InvalidDependencyException(Reason.DUPLICATE, taskId, dependencyId,
                taskId + " declara a dependência " + dependencyId + " mais de uma vez");
    }

    public static InvalidDependencyException unknownTask(Object taskId) {
        return new InvalidDependencyException(Reason.UNKNOWN_TASK, taskId, null, "tarefa inexistente: " + taskId);
    }

    public static InvalidDependencyException unknownDependency(Object taskId, Object dependencyId) {
        return new InvalidDependencyException(Reason.UNKNOWN_DEPENDENCY, taskId, dependencyId,
                taskId + " depende de " + dependencyId + ", que não existe");
    }

    /** {@code taskId} está {@code status} (concluída ou cancelada) e não pode ganhar dependências. */
    public static InvalidDependencyException closedTask(Object taskId, Object dependencyId, TaskStatus status) {
        InvalidDependencyException e = new InvalidDependencyException(Reason.CLOSED_TASK, taskId, dependencyId,
                "a tarefa " + taskId + " está " + status + " e não pode ganhar dependências; reabra-a antes");
        e.addDetail("status", status);
        return e;
    }

    /** @param what o que veio nulo, para a mensagem (ex.: "há uma tarefa com id nulo") */
    public static InvalidDependencyException nullValue(String what) {
        return new InvalidDependencyException(Reason.NULL_VALUE, null, null, what);
    }
}
