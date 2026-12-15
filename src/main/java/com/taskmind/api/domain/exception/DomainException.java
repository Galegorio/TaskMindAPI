package com.taskmind.api.domain.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Base das exceções de regra de negócio. Sem dependências de framework: o domínio diz só a <b>natureza</b> do erro
 * ({@link Kind}); a camada web decide o status HTTP. Assim um único handler cobre todas as subclasses.
 *
 * <p>Uma subclasse passa {@code code} e {@code kind} ao construtor e, se tiver dados estruturados, chama
 * {@link #addDetail} no próprio construtor. A base garante o resto: código não vazio, campos extras na ordem em que
 * foram adicionados e sem sobrescrever {@code error}, {@code code} ou {@code message} da resposta.
 */
public abstract class DomainException extends RuntimeException {

    /**
     * Natureza do erro. A camada web mapeia: NOT_FOUND → 404, CONFLICT → 409, OUTDATED → 412, INVALID → 422,
     * FORBIDDEN → 403, PRECONDITION_REQUIRED → 428.
     */
    public enum Kind {
        /** O recurso pedido não existe. */
        NOT_FOUND,
        /** O pedido é válido, mas conflita com o estado atual. */
        CONFLICT,
        /** O cliente partiu de uma versão antiga do recurso. */
        OUTDATED,
        /** O pedido em si é inválido pelas regras de negócio. */
        INVALID,
        /** Quem pede não tem permissão para a operação. */
        FORBIDDEN,
        /** A operação exige uma condição que o pedido não trouxe (ex.: {@code If-Match}). */
        PRECONDITION_REQUIRED
    }

    /** Chaves que a camada web já usa no corpo da resposta. */
    private static final Set<String> RESERVED_KEYS = Set.of("error", "code", "message");

    private final String code;
    private final Kind kind;
    private final Map<String, Object> details = new LinkedHashMap<>();

    /**
     * @param code    código estável, ex.: {@code TASK_NOT_FOUND}
     * @param kind    natureza do erro
     * @param message texto para pessoas
     */
    protected DomainException(String code, Kind kind, String message) {
        super(message);
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("o código do erro não pode ser vazio");
        }
        this.code = code;
        this.kind = Objects.requireNonNull(kind, "kind não pode ser nulo");
    }

    /** Código estável do erro, ex.: {@code TASK_NOT_FOUND}. */
    public final String code() {
        return code;
    }

    public final Kind kind() {
        return kind;
    }

    /** Nome do erro no campo {@code error} da resposta. Padrão: o nome simples da classe. */
    public String errorName() {
        return getClass().getSimpleName();
    }

    /** Campos extras para o corpo da resposta (ex.: {@code cycle}, {@code dependents}), na ordem em que entraram. */
    public final Map<String, Object> details() {
        return Collections.unmodifiableMap(details);
    }

    /**
     * Acrescenta um campo extra. Para uso no construtor da subclasse.
     *
     * @throws IllegalArgumentException chave vazia, reservada ({@code error}, {@code code}, {@code message}) ou
     *                                  repetida, ou valor nulo
     */
    protected final void addDetail(String key, Object value) {
        if (key == null || key.isBlank() || RESERVED_KEYS.contains(key)) {
            throw new IllegalArgumentException("chave de detalhe inválida ou reservada: " + key);
        }
        if (value == null) {
            throw new IllegalArgumentException("o detalhe " + key + " não pode ser nulo");
        }
        if (details.putIfAbsent(key, value) != null) {
            throw new IllegalArgumentException("detalhe repetido: " + key);
        }
    }
}
