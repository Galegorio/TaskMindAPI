package com.taskmind.api.domain;

import com.taskmind.api.domain.enums.TaskStatus;
import java.nio.charset.StandardCharsets;

/**
 * Tarefa. Imutável e sempre válida: a validação acontece na construção.
 *
 * <p>{@code status} é a única fonte de verdade do ciclo de vida; {@link #completed()} é derivado dele (e existe
 * para a resposta HTTP, que ainda publica {@code completed} por compatibilidade). {@link TaskStatus#BLOCKED} nunca é
 * gravado: é derivado das dependências (ver {@link TaskStatus#effective(TaskStatus, boolean)}).
 *
 * @param id       identificador inteiro
 * @param title    nome da tarefa (não vazio, até {@link #MAX_TITLE_LENGTH} caracteres)
 * @param priority prioridade de {@link #MIN_PRIORITY} (menor) a {@link #MAX_PRIORITY} (maior)
 * @param status   estado gravado (PENDING, IN_PROGRESS, COMPLETED ou CANCELLED)
 */
public record Task(int id, String title, int priority, TaskStatus status) {

    /** Menor prioridade aceita. Fonte única da escala: domínio e anotações da camada web usam estas constantes. */
    public static final int MIN_PRIORITY = 1;
    /** Maior prioridade aceita. */
    public static final int MAX_PRIORITY = 5;
    /** Tamanho máximo do título. Fonte única, como a escala de prioridade. */
    public static final int MAX_TITLE_LENGTH = 200;
    /**
     * Tamanho máximo da descrição. A descrição é guardada fora deste record (em {@code StoredTask}), mas o limite é
     * regra da tarefa e fica aqui, junto dos outros, para a camada web não depender do repositório.
     */
    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    public Task {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("title não pode ser vazio");
        }
        requireStorable("title", title);
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException(
                    "title deve ter até " + MAX_TITLE_LENGTH + " caracteres (recebido " + title.length() + ")");
        }
        requirePriority(priority);
        if (status == null) {
            throw new IllegalArgumentException("status não pode ser nulo");
        }
        if (!status.isPersistable()) {
            throw new IllegalArgumentException("o estado " + status + " é derivado e não pode ser gravado");
        }
    }

    /** Forma original: {@code completed=true} vira COMPLETED; {@code false} vira PENDING. */
    public Task(int id, String title, int priority, boolean completed) {
        this(id, title, priority, completed ? TaskStatus.COMPLETED : TaskStatus.PENDING);
    }

    /**
     * Recusa texto que o banco não guarda como veio: o caractere NUL e Unicode inválido (metade de um par substituto,
     * que seria gravada como {@code ?}).
     *
     * @throws IllegalArgumentException texto inválido
     */
    public static void requireStorable(String field, String text) {
        if (text.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException(field + " não pode conter o caractere NUL");
        }
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(text)) {
            throw new IllegalArgumentException(field + " contém Unicode inválido");
        }
    }

    /** Derivado de {@code status}: a tarefa está concluída. */
    public boolean completed() {
        return status == TaskStatus.COMPLETED;
    }

    /** Cópia com outro estado. Não valida a transição: isso é do serviço. */
    public Task withStatus(TaskStatus newStatus) {
        return new Task(id, title, priority, newStatus);
    }

    /**
     * Valida a prioridade contra {@link #MIN_PRIORITY}..{@link #MAX_PRIORITY}. Compartilhada com quem também
     * recebe prioridades (ex.: {@code RankableTask}), para a regra e a mensagem serem as mesmas.
     *
     * @throws IllegalArgumentException fora do intervalo
     */
    public static void requirePriority(int priority) {
        if (priority < MIN_PRIORITY || priority > MAX_PRIORITY) {
            throw new IllegalArgumentException("priority deve estar entre " + MIN_PRIORITY + " e " + MAX_PRIORITY
                    + " (recebido " + priority + ")");
        }
    }
}
