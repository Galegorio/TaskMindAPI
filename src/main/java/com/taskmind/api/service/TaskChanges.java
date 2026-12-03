package com.taskmind.api.service;

import com.taskmind.api.domain.Task;
import com.taskmind.api.repository.StoredTask;
import java.time.Instant;
import java.util.Optional;

/**
 * Alterações parciais de uma tarefa. O estado não muda por aqui: isso é do {@code TaskService#transition}.
 *
 * <ul>
 *   <li>{@code title} e {@code priority}: {@code null} mantém o valor atual (são obrigatórios, não se apagam);</li>
 *   <li>{@code description} e {@code dueAt}: {@code null} mantém; {@code Optional.empty()} apaga;
 *       {@code Optional.of(v)} troca pelo valor.</li>
 * </ul>
 *
 * <p>O {@code Optional} como componente é deliberado: é o jeito mais simples de representar os três casos de um
 * PATCH (ausente, nulo, valor) sem um tipo próprio.
 */
public record TaskChanges(String title, Integer priority, Optional<String> description, Optional<Instant> dueAt) {

    /** Nenhuma alteração. */
    public static TaskChanges none() {
        return new TaskChanges(null, null, null, null);
    }

    /**
     * Aplica as alterações sobre {@code current}. Não mexe em estado nem em {@code updatedAt} (quem chama decide se
     * houve mudança de fato).
     *
     * @throws IllegalArgumentException título ou prioridade inválidos (validados por {@link Task})
     */
    public StoredTask applyTo(StoredTask current) {
        Task old = current.task();
        Task renewed = new Task(old.id(),
                title != null ? title : old.title(),
                priority != null ? priority : old.priority(),
                old.status());
        return current.withTask(renewed).withDetails(
                description != null ? description.orElse(null) : current.description(),
                dueAt != null ? dueAt.orElse(null) : current.dueAt());
    }
}
