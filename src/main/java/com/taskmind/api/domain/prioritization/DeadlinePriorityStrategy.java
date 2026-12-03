package com.taskmind.api.domain.prioritization;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * Prazo mais próximo primeiro (tarefas sem prazo por último). Desempates: maior prioridade, criada primeiro e,
 * por fim, id em ordem alfabética.
 *
 * <p>Não usa a janela de urgência: o prazo, por si, já ordena. Tarefas atrasadas (prazo no passado) vêm na
 * frente por terem os menores prazos.
 *
 * <p>A ordem é total (o id é único), então o resultado não depende da ordem de entrada. Sem estado: uma instância
 * pode ser compartilhada ({@link #INSTANCE}).
 */
public final class DeadlinePriorityStrategy implements PrioritizationStrategy {

    /** Instância compartilhável: a classe não tem estado. */
    public static final DeadlinePriorityStrategy INSTANCE = new DeadlinePriorityStrategy();

    private static final Comparator<RankableTask> ORDER = Ranking.BY_DUE_NULLS_LAST
            .thenComparing(Ranking.BY_PRIORITY_DESC)
            .thenComparing(Ranking.OLDEST_THEN_ID);

    /**
     * @param now não afeta a ordem (o prazo absoluto já ordena); obrigatório (contrato de
     *            {@link PrioritizationStrategy})
     */
    @Override
    public List<RankableTask> rank(List<RankableTask> tasks, Instant now) {
        return Ranking.filterAndSort(tasks, now, ORDER);
    }
}
