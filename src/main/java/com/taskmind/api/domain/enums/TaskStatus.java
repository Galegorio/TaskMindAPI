package com.taskmind.api.domain.enums;

import com.taskmind.api.domain.exception.InvalidTaskTransitionException;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Estado de uma tarefa. Sem dependências de framework.
 *
 * <p>{@link #BLOCKED} é um estado <b>derivado</b>: nunca é gravado nem pode ser escolhido como destino de uma
 * transição. Ele só existe como resultado de {@link #effective(TaskStatus, boolean)}, quando a tarefa tem
 * dependências ainda não concluídas. Assim o grafo de dependências continua sendo a única fonte dessa informação.
 *
 * <p>Transições permitidas:
 *
 * <pre>
 * PENDING     -> IN_PROGRESS, COMPLETED, CANCELLED
 * IN_PROGRESS -> PENDING, COMPLETED, CANCELLED
 * COMPLETED   -> PENDING            (reabertura)
 * CANCELLED   -> (nenhuma)
 * BLOCKED     -> (nenhuma; derivado)
 * </pre>
 */
public enum TaskStatus {
    PENDING,
    IN_PROGRESS,
    BLOCKED,
    COMPLETED,
    CANCELLED;

    private static final Set<TaskStatus> FROM_PENDING =
            Collections.unmodifiableSet(EnumSet.of(IN_PROGRESS, COMPLETED, CANCELLED));
    private static final Set<TaskStatus> FROM_IN_PROGRESS =
            Collections.unmodifiableSet(EnumSet.of(PENDING, COMPLETED, CANCELLED));
    private static final Set<TaskStatus> FROM_COMPLETED = Collections.unmodifiableSet(EnumSet.of(PENDING));
    private static final Set<TaskStatus> NONE = Collections.unmodifiableSet(EnumSet.noneOf(TaskStatus.class));

    /** Estados que uma tarefa pode ter quando gravada. {@link #BLOCKED} fica de fora por ser derivado. */
    public boolean isPersistable() {
        return this != BLOCKED;
    }

    /** Concluída ou cancelada: não entra mais na fila de trabalho. */
    public boolean isClosed() {
        return this == COMPLETED || this == CANCELLED;
    }

    /**
     * Destinos permitidos a partir deste estado pela tabela de ciclo de vida (sem olhar dependências). É a única
     * fonte da tabela: {@link #canTransitionTo} e as mensagens de erro usam este método. Conjunto imutável.
     */
    public Set<TaskStatus> allowedTransitions() {
        return switch (this) {
            case PENDING -> FROM_PENDING;
            case IN_PROGRESS -> FROM_IN_PROGRESS;
            case COMPLETED -> FROM_COMPLETED;
            case CANCELLED, BLOCKED -> NONE;
        };
    }

    /**
     * Diz se a mudança deste estado para {@code target} é permitida pelas regras de ciclo de vida (sem olhar
     * dependências).
     */
    public boolean canTransitionTo(TaskStatus target) {
        return target != null && allowedTransitions().contains(target);
    }

    /**
     * Valida a transição e levanta {@link InvalidTaskTransitionException} (HTTP 409 na camada web) se ela não for
     * permitida.
     *
     * <p>Além da tabela de transições: uma tarefa com dependências pendentes não pode ser iniciada nem concluída.
     * Cancelar e reabrir continuam permitidos.
     *
     * @param target                 estado desejado
     * @param hasPendingDependencies se a tarefa tem alguma dependência ainda não concluída
     */
    public void requireTransitionTo(TaskStatus target, boolean hasPendingDependencies) {
        if (target == null) {
            throw new IllegalArgumentException("o estado de destino não pode ser nulo");
        }
        if (target == BLOCKED) {
            throw InvalidTaskTransitionException.derivedStatus(this, target);
        }
        if (!canTransitionTo(target)) {
            throw InvalidTaskTransitionException.notAllowed(this, target);
        }
        boolean startsOrFinishes = target == IN_PROGRESS || target == COMPLETED;
        if (startsOrFinishes && hasPendingDependencies) {
            throw InvalidTaskTransitionException.pendingDependencies(this, target);
        }
    }

    /**
     * Estado efetivo: o estado gravado, exceto que tarefas abertas com dependências pendentes aparecem como
     * {@link #BLOCKED}. Tarefas concluídas ou canceladas mantêm o próprio estado.
     */
    public static TaskStatus effective(TaskStatus stored, boolean hasPendingDependencies) {
        if (stored == null) {
            throw new IllegalArgumentException("o estado gravado não pode ser nulo");
        }
        if (!stored.isPersistable()) {
            throw new IllegalArgumentException("BLOCKED não é um estado gravável");
        }
        if (hasPendingDependencies && !stored.isClosed()) {
            return BLOCKED;
        }
        return stored;
    }
}
