package com.taskmind.api.domain;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Fila de tarefas pendentes na forma original (v0.1), sobre {@link Task}. Sem dependências de framework. Concluídas e
 * canceladas não entram; tarefas bloqueadas por dependências não são vistas aqui (quem conhece o grafo é o serviço).
 *
 * <p><b>A API não usa esta classe.</b> O {@code TaskService} monta a fila com
 * {@link com.taskmind.api.domain.prioritization.BasicPriorityStrategy}, que aplica a mesma regra sobre
 * {@link com.taskmind.api.domain.prioritization.RankableTask} e também trata bloqueio e prazos. As duas precisam dar
 * o mesmo resultado; o {@code PendingTasksTest} garante isso. Ao mudar a regra, mude as duas (ou remova esta).
 */
public final class PendingTasks {

    private static final Comparator<Task> BY_PRIORITY_DESC = Comparator.comparingInt(Task::priority).reversed();

    private PendingTasks() {
    }

    /**
     * IDs das tarefas pendentes, da maior para a menor prioridade.
     *
     * <p>Empates mantêm a ordem original da lista: {@code Stream.sorted()} é estável em streams ordenados, e um
     * comparador invertido não inverte empates. A lista recebida não é modificada; o resultado é imutável.
     * Complexidade: O(n log n) em tempo e O(n) em espaço.
     *
     * @throws IllegalArgumentException se a lista for nula
     * @throws NullPointerException     se a lista contiver um elemento nulo
     */
    public static List<Integer> ids(List<Task> tasks) {
        if (tasks == null) {
            throw new IllegalArgumentException("a lista de tarefas não pode ser nula");
        }
        return tasks.stream()
                .map(t -> Objects.requireNonNull(t, "a lista contém uma tarefa nula"))
                .filter(t -> !t.status().isClosed())
                .sorted(BY_PRIORITY_DESC)
                .map(Task::id)
                .toList();
    }
}
