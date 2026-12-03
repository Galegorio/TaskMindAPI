package com.taskmind.api.domain.prioritization;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Peças comuns às estratégias de priorização. Visível só neste pacote: quem usa uma {@link PrioritizationStrategy}
 * enxerga apenas {@link PrioritizationStrategy#rank}.
 */
final class Ranking {

    /** Maior prioridade primeiro. */
    static final Comparator<RankableTask> BY_PRIORITY_DESC =
            Comparator.comparingInt(RankableTask::priority).reversed();

    /** Prazo mais próximo primeiro; sem prazo vem depois de todos. */
    static final Comparator<RankableTask> BY_DUE_NULLS_LAST =
            Comparator.comparing(RankableTask::dueAt, Comparator.nullsLast(Comparator.naturalOrder()));

    private Ranking() {
    }

    /**
     * Desempate final das estratégias com ordem total: criada primeiro e, por fim, id em ordem alfabética. Como o id
     * é único, nunca sobra empate, e o resultado não depende da ordem de entrada.
     */
    static final Comparator<RankableTask> OLDEST_THEN_ID =
            Comparator.comparing(RankableTask::createdAt).thenComparing(RankableTask::id);

    /**
     * Valida a entrada, filtra os elegíveis e ordena com o comparador.
     *
     * <p>Toda estratégia passa por aqui, então o contrato de {@link PrioritizationStrategy#rank} vale para todas.
     * {@code now} entra só para essa validação ({@code now} obrigatório), já que quem ordena é o comparador.
     *
     * <p>A ordenação é estável ({@code Stream.sorted} sobre fluxo ordenado): empates mantêm a ordem de entrada. O
     * resultado é imutável e a lista recebida não muda.
     *
     * @throws IllegalArgumentException lista ou {@code now} nulo
     * @throws NullPointerException     lista com tarefa nula
     */
    static List<RankableTask> filterAndSort(List<RankableTask> tasks, Instant now, Comparator<RankableTask> order) {
        if (tasks == null) {
            throw new IllegalArgumentException("a lista de tarefas não pode ser nula");
        }
        if (now == null) {
            throw new IllegalArgumentException("o instante de referência não pode ser nulo");
        }
        return tasks.stream()
                .map(t -> Objects.requireNonNull(t, "a lista contém uma tarefa nula"))
                .filter(RankableTask::isEligible)
                .sorted(order)
                .toList();
    }
}
