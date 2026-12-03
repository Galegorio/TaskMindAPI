package com.taskmind.api.domain.prioritization;

import java.time.Instant;
import java.util.List;

/**
 * Regra original da API: prioridade decrescente; empates mantêm a ordem em que as tarefas foram recebidas.
 *
 * <p>Diferente das outras estratégias, não há desempate por criação ou id: a ordem de entrada <b>é</b> o desempate.
 * Quem chama decide essa ordem (o {@code TaskService} passa as tarefas na ordem de cadastro).
 *
 * <p>Não usa prazos nem urgência: {@code now} não afeta a ordem, mas é obrigatório como em toda estratégia.
 * Sem estado: uma instância pode ser compartilhada ({@link #INSTANCE}).
 */
public final class BasicPriorityStrategy implements PrioritizationStrategy {

    /** Instância compartilhável: a classe não tem estado. */
    public static final BasicPriorityStrategy INSTANCE = new BasicPriorityStrategy();

    /**
     * @param now não afeta a ordem; obrigatório (contrato de {@link PrioritizationStrategy})
     */
    @Override
    public List<RankableTask> rank(List<RankableTask> tasks, Instant now) {
        return Ranking.filterAndSort(tasks, now, Ranking.BY_PRIORITY_DESC);
    }
}
