package com.taskmind.api.repository;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Tarefa como guardada: o {@link Task} de domínio mais os dados de rastreio e as dependências. Imutável e sempre
 * consistente: as regras abaixo valem na construção, então nenhum caminho grava um registro incoerente.
 *
 * <ul>
 *   <li>{@code completedAt} existe se, e somente se, a tarefa está {@link TaskStatus#COMPLETED};
 *   <li>{@code updatedAt} não é anterior a {@code createdAt};
 *   <li>{@code dependsOn} não tem nulos nem o id da própria tarefa;
 *   <li>{@code description} tem até {@link Task#MAX_DESCRIPTION_LENGTH} caracteres e nenhum caractere NUL ou Unicode
 *       inválido;
 *   <li>{@code dueAt} fica entre {@link #MIN_INSTANT} e {@link #MAX_INSTANT};
 *   <li>todos os instantes têm precisão de <b>microssegundos</b> (o que o PostgreSQL guarda): frações menores são
 *       descartadas na construção, então o que a API devolve é exatamente o que fica gravado.
 * </ul>
 *
 * @param task        tarefa de domínio (id, título, prioridade, estado)
 * @param description descrição opcional
 * @param createdAt   quando foi cadastrada
 * @param updatedAt   última alteração (estado, dados ou dependências)
 * @param dueAt       prazo opcional
 * @param completedAt quando foi concluída; {@code null} se não está concluída
 * @param dependsOn   ids de que a tarefa depende, na ordem declarada
 */
public record StoredTask(Task task, String description, Instant createdAt, Instant updatedAt, Instant dueAt,
                         Instant completedAt, Set<Integer> dependsOn) {

    /** Menor prazo aceito (início do ano 1): datas fora de 1..9999 não são prazos reais. */
    public static final Instant MIN_INSTANT = Instant.parse("0001-01-01T00:00:00Z");
    /** Maior prazo aceito (fim do ano 9999). */
    public static final Instant MAX_INSTANT = Instant.parse("9999-12-31T23:59:59.999999Z");

    public StoredTask {
        requireNonNull(task, "task");
        requireNonNull(createdAt, "createdAt");
        requireNonNull(updatedAt, "updatedAt");
        requireNonNull(dependsOn, "dependsOn");
        if (description != null && description.length() > Task.MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("description deve ter até " + Task.MAX_DESCRIPTION_LENGTH
                    + " caracteres (recebido " + description.length() + ")");
        }
        if (description != null) {
            Task.requireStorable("description", description);
        }
        if (dueAt != null) {
            requireInRange("dueAt", dueAt);
        }
        createdAt = micros(createdAt);
        updatedAt = micros(updatedAt);
        dueAt = micros(dueAt);
        completedAt = micros(completedAt);
        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "updatedAt (" + updatedAt + ") é anterior a createdAt (" + createdAt + ")");
        }
        boolean completed = task.status() == TaskStatus.COMPLETED;
        if (completed != (completedAt != null)) {
            throw new IllegalArgumentException("completedAt e status são inconsistentes: status=" + task.status()
                    + ", completedAt=" + completedAt);
        }
        Set<Integer> copy = new LinkedHashSet<>();
        for (Integer dep : dependsOn) {
            if (dep == null) {
                throw new IllegalArgumentException("dependsOn não pode ter ids nulos");
            }
            if (dep == task.id()) {
                throw new IllegalArgumentException("a tarefa " + task.id() + " não pode depender de si mesma");
            }
            copy.add(dep);
        }
        dependsOn = Collections.unmodifiableSet(copy);
    }

    static void requireInRange(String field, Instant instant) {
        if (instant.isBefore(MIN_INSTANT) || instant.isAfter(MAX_INSTANT)) {
            throw new IllegalArgumentException(field + " deve estar entre " + MIN_INSTANT + " e " + MAX_INSTANT
                    + " (recebido " + instant + ")");
        }
    }

    private static Instant micros(Instant instant) {
        return instant == null ? null : instant.truncatedTo(ChronoUnit.MICROS);
    }

    private static void requireNonNull(Object value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " é obrigatório");
        }
    }

    /** Troca os dados da tarefa sem mudar o estado (o estado muda só por {@link #withStatus}). */
    public StoredTask withTask(Task newTask) {
        return new StoredTask(newTask, description, createdAt, updatedAt, dueAt, completedAt, dependsOn);
    }

    /**
     * Muda o estado num passo só: {@code completedAt} acompanha (preenchido ao concluir, limpo nos demais) e
     * {@code updatedAt} vira {@code now}. Não valida a transição: isso é do domínio ({@link TaskStatus}).
     */
    public StoredTask withStatus(TaskStatus newStatus, Instant now) {
        Instant newCompletedAt = newStatus == TaskStatus.COMPLETED ? now : null;
        return new StoredTask(task.withStatus(newStatus), description, createdAt, now, dueAt, newCompletedAt,
                dependsOn);
    }

    public StoredTask withDetails(String newDescription, Instant newDueAt) {
        return new StoredTask(task, newDescription, createdAt, updatedAt, newDueAt, completedAt, dependsOn);
    }

    public StoredTask withUpdatedAt(Instant newUpdatedAt) {
        return new StoredTask(task, description, createdAt, newUpdatedAt, dueAt, completedAt, dependsOn);
    }

    public StoredTask withDependsOn(Set<Integer> newDependsOn) {
        return new StoredTask(task, description, createdAt, updatedAt, dueAt, completedAt, newDependsOn);
    }
}
