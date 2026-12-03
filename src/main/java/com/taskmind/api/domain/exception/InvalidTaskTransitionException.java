package com.taskmind.api.domain.exception;

import com.taskmind.api.domain.enums.TaskStatus;
import java.util.List;
import java.util.Set;

/**
 * Mudança de estado não permitida. A camada web responde HTTP 409 com {@link #CODE}, os estados em {@code from}
 * (o gravado) e {@code to} (o pedido), o motivo em {@code reason} e, quando a recusa vem da tabela de transições,
 * os destinos possíveis em {@code allowed}: o cliente decide o que fazer sem ler a mensagem.
 *
 * <p>Criada pelas fábricas estáticas, para que motivo, campos e mensagem sempre combinem.
 */
public class InvalidTaskTransitionException extends DomainException {

    public static final String CODE = "INVALID_TASK_TRANSITION";

    /** Por que a transição foi recusada. Os nomes fazem parte do contrato da API. */
    public enum Reason {
        /** Pediu {@code BLOCKED}, que é derivado das dependências. */
        DERIVED_STATUS,
        /** A tarefa já está no estado pedido. */
        SAME_STATUS,
        /** O estado atual é final: não sai dele. */
        FINAL_STATUS,
        /** A tabela de transições não permite esse par. */
        NOT_ALLOWED,
        /** Iniciar ou concluir com dependências ainda não concluídas. */
        PENDING_DEPENDENCIES,
        /**
         * Reabrir uma tarefa concluída da qual dependem tarefas também concluídas: elas ficariam encerradas com um
         * pré-requisito em aberto. Os IDs vêm em {@code dependents}; reabra-as antes.
         */
        COMPLETED_DEPENDENTS
    }

    private final TaskStatus from;
    private final TaskStatus to;
    private final Reason reason;

    private InvalidTaskTransitionException(TaskStatus from, TaskStatus to, Reason reason, String detail,
                                           boolean includeAllowed) {
        super(CODE, Kind.CONFLICT, "não é possível mudar de " + from + " para " + to + ": " + detail);
        this.from = from;
        this.to = to;
        this.reason = reason;
        addDetail("from", from);
        addDetail("to", to);
        addDetail("reason", reason);
        if (includeAllowed) {
            addDetail("allowed", List.copyOf(from.allowedTransitions()));
        }
    }

    /** Pediu {@code BLOCKED} diretamente. */
    public static InvalidTaskTransitionException derivedStatus(TaskStatus from, TaskStatus to) {
        return new InvalidTaskTransitionException(from, to, Reason.DERIVED_STATUS,
                to + " é derivado das dependências e não pode ser definido diretamente", false);
    }

    /**
     * A tabela de transições recusa {@code from → to}. O motivo é escolhido aqui: mesmo estado, estado final ou par
     * não permitido. A resposta traz {@code allowed} para o cliente oferecer só as opções válidas.
     */
    public static InvalidTaskTransitionException notAllowed(TaskStatus from, TaskStatus to) {
        Set<TaskStatus> allowed = from.allowedTransitions();
        if (to == from) {
            return new InvalidTaskTransitionException(from, to, Reason.SAME_STATUS,
                    "a tarefa já está em " + from, true);
        }
        if (allowed.isEmpty()) {
            return new InvalidTaskTransitionException(from, to, Reason.FINAL_STATUS,
                    "transição não permitida; " + from + " é um estado final", true);
        }
        return new InvalidTaskTransitionException(from, to, Reason.NOT_ALLOWED,
                "transição não permitida; a partir de " + from + " só é possível ir para " + allowed, true);
    }

    /** Iniciar ou concluir uma tarefa que ainda tem dependências não concluídas. */
    public static InvalidTaskTransitionException pendingDependencies(TaskStatus from, TaskStatus to) {
        return new InvalidTaskTransitionException(from, to, Reason.PENDING_DEPENDENCIES,
                "a tarefa possui dependências pendentes", false);
    }

    /** Reabrir {@code from} deixaria as tarefas concluídas {@code dependents} com pré-requisito em aberto. */
    public static InvalidTaskTransitionException completedDependents(TaskStatus from, TaskStatus to,
                                                                     List<Integer> dependents) {
        if (dependents == null || dependents.isEmpty()) {
            throw new IllegalArgumentException("a lista de dependentes concluídas não pode ser vazia");
        }
        InvalidTaskTransitionException e = new InvalidTaskTransitionException(from, to, Reason.COMPLETED_DEPENDENTS,
                "as tarefas concluídas " + dependents + " dependem desta; reabra-as antes", false);
        e.addDetail("dependents", List.copyOf(dependents));
        return e;
    }

    public TaskStatus from() {
        return from;
    }

    public TaskStatus to() {
        return to;
    }

    public Reason reason() {
        return reason;
    }
}
