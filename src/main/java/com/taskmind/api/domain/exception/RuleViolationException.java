package com.taskmind.api.domain.exception;

import java.util.Map;

/**
 * Regra violada fora do núcleo de tarefas (organizações, membros, permissões, contrato do {@code /api/v1}) e erros de
 * tarefa já traduzidos para o {@code /api/v1}. Segue o formato de toda {@link DomainException}: código estável,
 * natureza e detalhes.
 */
public final class RuleViolationException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final String errorName;

    /**
     * @param errorName valor do campo {@code error} da resposta (ex.: {@code Forbidden})
     * @param details   campos extras da resposta, na ordem do mapa
     */
    public RuleViolationException(String code, Kind kind, String errorName, String message,
            Map<String, ?> details) {
        super(code, kind, message);
        this.errorName = errorName;
        details.forEach(this::addDetail);
    }

    public RuleViolationException(String code, Kind kind, String errorName, String message) {
        this(code, kind, errorName, message, Map.of());
    }

    @Override
    public String errorName() {
        return errorName;
    }
}
