package com.taskmind.api.service;

import com.taskmind.api.domain.Task;
import com.taskmind.api.repository.StoredTask;
import java.time.Instant;

/**
 * Tarefa pronta para exibição: o registro gravado mais o que é derivado ({@code blocked}).
 *
 * <p>Contém o {@link StoredTask} em vez de copiar seus campos: as regras de consistência dele (ex.: {@code completedAt}
 * só se concluída) valem aqui também, e um campo novo no registro não precisa ser repetido. Os acessores abaixo
 * mantêm a forma plana de antes ({@code view.task()}, {@code view.dueAt()} etc.), então quem usa não muda.
 *
 * @param stored  o registro gravado
 * @param blocked a tarefa está aberta (não concluída nem cancelada) e tem dependência pendente
 */
public record TaskView(StoredTask stored, boolean blocked) {

    /** @throws IllegalArgumentException registro nulo, ou bloqueio numa tarefa concluída ou cancelada */
    public TaskView {
        if (stored == null) {
            throw new IllegalArgumentException("stored é obrigatório");
        }
        if (blocked && stored.task().status().isClosed()) {
            throw new IllegalArgumentException("a tarefa " + stored.task().id() + " está " + stored.task().status()
                    + " e não pode estar bloqueada");
        }
    }

    public Task task() {
        return stored.task();
    }

    public String description() {
        return stored.description();
    }

    public Instant createdAt() {
        return stored.createdAt();
    }

    public Instant updatedAt() {
        return stored.updatedAt();
    }

    public Instant dueAt() {
        return stored.dueAt();
    }

    public Instant completedAt() {
        return stored.completedAt();
    }
}
