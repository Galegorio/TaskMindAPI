package com.taskmind.api.domain.exception;

import java.util.List;
import java.util.Objects;

/**
 * A tarefa não pode ser excluída porque outras dependem dela. A camada web responde HTTP 409 com o ID em
 * {@code taskId} e quem depende dela em {@code dependents}: o cliente sabe quais dependências remover antes.
 */
public class TaskHasDependentsException extends DomainException {

    public static final String CODE = "TASK_HAS_DEPENDENTS";

    private final int taskId;
    private final List<Integer> dependents;

    /**
     * @param taskId     tarefa que se tentou excluir
     * @param dependents tarefas que dependem dela (ao menos uma, sem nulos)
     * @throws IllegalArgumentException lista nula, vazia ou com nulos (erro de programação de quem chama)
     */
    public TaskHasDependentsException(int taskId, List<Integer> dependents) {
        super(CODE, Kind.CONFLICT, message(taskId, requireDependents(dependents)));
        this.taskId = taskId;
        this.dependents = List.copyOf(dependents);
        addDetail("taskId", taskId);
        addDetail("dependents", this.dependents);
    }

    public int taskId() {
        return taskId;
    }

    public List<Integer> dependents() {
        return dependents;
    }

    /** Roda antes de {@code super}: sem dependentes, a exceção não teria motivo. */
    private static List<Integer> requireDependents(List<Integer> dependents) {
        // contains(null) lançaria NPE em listas de List.of; por isso o anyMatch
        if (dependents == null || dependents.isEmpty() || dependents.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("é preciso ao menos um dependente, sem nulos: " + dependents);
        }
        return dependents;
    }

    private static String message(int taskId, List<Integer> dependents) {
        String who = dependents.size() == 1
                ? "a tarefa " + dependents.get(0) + " depende"
                : "as tarefas " + dependents + " dependem";
        return "a tarefa " + taskId + " não pode ser excluída: " + who + " dela (remova essas dependências antes)";
    }
}
