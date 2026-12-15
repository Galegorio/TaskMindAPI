package com.taskmind.api.tenancy;

import java.util.Objects;
import java.util.UUID;

/**
 * A organização (e o autor) da operação em andamento nesta thread. O repositório de tarefas filtra toda leitura e
 * escrita por ela; sem escopo aberto, ele recusa a operação (falha fechada) em vez de ver dados de todas.
 *
 * <p>Quem abre o escopo já conferiu a permissão: as rotas antigas ({@code /api}) abrem o da organização legada; o
 * {@code /api/v1} abre o da organização da URL, depois de checar o vínculo do usuário.
 *
 * <pre>{@code
 * try (TenantContext.Scope scope = TenantContext.open(orgId, subject)) {
 *     service.create(...);
 * }
 * }</pre>
 */
public final class TenantContext {

    /** Organização das tarefas das rotas antigas e das que existiam antes do multi-tenant. */
    public static final UUID LEGACY_ORGANIZATION = new UUID(0L, 0L);

    private static final ThreadLocal<Current> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    /**
     * @param organizationId organização da operação
     * @param actor          quem a faz ({@code sub} do token); {@code null} nas rotas antigas, sem usuário
     */
    public record Current(UUID organizationId, String actor) {
        public Current {
            Objects.requireNonNull(organizationId, "organizationId");
        }
    }

    /** Escopo aberto por {@link #open}; fechá-lo restaura o anterior (escopos podem se aninhar). */
    public static final class Scope implements AutoCloseable {
        private final Current previous;
        private boolean closed;

        private Scope(Current previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /** Passa a operar na organização dada até o {@link Scope} ser fechado. */
    public static Scope open(UUID organizationId, String actor) {
        Current previous = CURRENT.get();
        CURRENT.set(new Current(organizationId, actor));
        return new Scope(previous);
    }

    /**
     * Sai de qualquer organização até o {@link Scope} ser fechado: manutenção que precisa enxergar todas (com Row-Level
     * Security, a conexão volta ao dono das tabelas).
     */
    public static Scope suspend() {
        Current previous = CURRENT.get();
        CURRENT.remove();
        return new Scope(previous);
    }

    /** O escopo em vigor, ou {@code null} se nenhum está aberto nesta thread. */
    public static Current current() {
        return CURRENT.get();
    }

    /**
     * O escopo em vigor.
     *
     * @throws IllegalStateException nenhum escopo aberto nesta thread
     */
    public static Current require() {
        Current current = CURRENT.get();
        if (current == null) {
            throw new IllegalStateException("operação de tarefas fora do escopo de uma organização");
        }
        return current;
    }

    /** A organização em vigor. @throws IllegalStateException nenhum escopo aberto */
    public static UUID organization() {
        return require().organizationId();
    }
}
