package com.taskmind.api.domain.prioritization;

import java.time.Instant;
import java.util.List;

/**
 * Estratégia de priorização. Cada aplicação consumidora pode escolher a que combina com o seu contexto sem
 * alterar a lógica central.
 *
 * <p>Contrato comum a todas as implementações, para que quem recebe uma estratégia qualquer possa trocá-la por outra
 * sem mudar o código que a chama:
 *
 * <ul>
 *   <li>{@code tasks} e {@code now} são obrigatórios em todas, mesmo nas que não usam {@code now};
 *   <li>só tarefas elegíveis ({@link RankableTask#isEligible()}) aparecem no resultado;
 *   <li>a lista recebida não é modificada e o resultado é imutável;
 *   <li>a ordem é determinística: mesma entrada (na mesma ordem) e mesmo {@code now}, mesma saída;
 *   <li>complexidade O(n log n).
 * </ul>
 */
public interface PrioritizationStrategy {

    /**
     * Ordena as tarefas elegíveis, da primeira a executar para a última.
     *
     * @param tasks lista de tarefas (sem nulos)
     * @param now   instante de referência para urgência e prazos
     * @throws IllegalArgumentException {@code tasks} ou {@code now} nulo
     * @throws NullPointerException     {@code tasks} contém uma tarefa nula
     */
    List<RankableTask> rank(List<RankableTask> tasks, Instant now);
}
