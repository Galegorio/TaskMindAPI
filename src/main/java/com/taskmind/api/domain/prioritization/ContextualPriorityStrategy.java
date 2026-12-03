package com.taskmind.api.domain.prioritization;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * Priorização contextual, na mesma ordem de critérios do TaskMindLogistics:
 *
 * <ol>
 *   <li>urgentes primeiro (prazo em até a janela de urgência, incluindo atrasadas);
 *   <li>maior prioridade;
 *   <li>menor tempo restante até o prazo (sem prazo vem depois);
 *   <li>criada primeiro;
 *   <li>id em ordem alfabética como desempate final.
 * </ol>
 *
 * <p>Chave de ordenação: {@code (nao_urgente, -prioridade, prazo, criacao, id)}.
 */
public final class ContextualPriorityStrategy implements PrioritizationStrategy {

    private final Duration urgentWindow;

    /** Usa a janela padrão de {@link Urgency#DEFAULT_WINDOW}. */
    public ContextualPriorityStrategy() {
        this(Urgency.DEFAULT_WINDOW);
    }

    /** @throws IllegalArgumentException janela nula ou negativa */
    public ContextualPriorityStrategy(Duration urgentWindow) {
        Urgency.requireWindow(urgentWindow);
        this.urgentWindow = urgentWindow;
    }

    /**
     * @param now instante de referência para a urgência
     */
    @Override
    public List<RankableTask> rank(List<RankableTask> tasks, Instant now) {
        // limite calculado uma vez, não a cada comparação (O(n log n) delas)
        Instant urgentUntil = Urgency.urgencyLimit(now, urgentWindow);
        Comparator<RankableTask> order = Comparator
                .comparing((RankableTask t) -> !Urgency.isDueBy(t, urgentUntil))
                .thenComparing(Ranking.BY_PRIORITY_DESC)
                .thenComparing(Ranking.BY_DUE_NULLS_LAST)
                .thenComparing(Ranking.OLDEST_THEN_ID);
        return Ranking.filterAndSort(tasks, now, order);
    }
}
