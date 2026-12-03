package com.taskmind.api.web;

import com.taskmind.api.domain.prioritization.RankableTask;
import com.taskmind.api.domain.prioritization.Urgency;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Corpo do POST /api/prioritization/rank.
 *
 * @param strategy            BASIC, DEADLINE ou CONTEXTUAL (padrão CONTEXTUAL)
 * @param now                 instante de referência; informe-o para um resultado reproduzível (padrão: agora)
 * @param urgentWindowMinutes janela de urgência em minutos, aceita frações (ex.: 0.5); usada só pela CONTEXTUAL
 *                            (padrão 30)
 * @param tasks               tarefas a ordenar (sem elementos nulos, no máximo {@value #MAX_TASKS}); os ids
 *                            precisam ser únicos
 */
public record RankRequest(
        RankStrategy strategy,
        Instant now,
        @DecimalMin("0") BigDecimal urgentWindowMinutes,
        @NotNull @Size(max = RankRequest.MAX_TASKS) List<@NotNull @Valid RankItem> tasks) {

    /**
     * Teto de tarefas por requisição. Ordenar é barato, mas sem limite um único corpo enorme ocuparia memória e CPU
     * do servidor; acima disto o cliente deve dividir o lote.
     */
    public static final int MAX_TASKS = 10_000;

    /** Copia a lista tolerando nulos: quem os recusa, com a mensagem certa, é o Bean Validation. */
    public RankRequest {
        tasks = tasks == null ? null : Collections.unmodifiableList(new ArrayList<>(tasks));
    }

    RankStrategy strategyOrDefault() {
        return strategy == null ? RankStrategy.CONTEXTUAL : strategy;
    }

    /** O {@code now} informado, ou {@code fallback} (o relógio da aplicação) se ausente. */
    Instant nowOr(Instant fallback) {
        return now == null ? fallback : now;
    }

    Duration windowOrDefault() {
        return urgentWindowMinutes == null ? Urgency.DEFAULT_WINDOW : Urgency.windowOfMinutes(urgentWindowMinutes);
    }

    /** Converte para o domínio; ids repetidos levantam {@link IllegalArgumentException} (HTTP 422). */
    List<RankableTask> toRankable() {
        Set<String> seen = new HashSet<>();
        for (RankItem item : tasks) {
            if (!seen.add(item.id())) {
                throw new IllegalArgumentException("id repetido em tasks: " + item.id());
            }
        }
        return tasks.stream().map(RankItem::toRankable).toList();
    }
}
