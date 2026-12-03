package com.taskmind.api.persistence;

import com.taskmind.api.repository.TaskEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Linha da tabela {@code task_history}. Só se insere: o histórico não muda. */
@Entity
@Table(name = "task_history")
class TaskEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id", nullable = false)
    private int taskId;

    @Column(nullable = false)
    private Instant at;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TaskEvent.Type type;

    @Column(length = 20)
    private String field;

    @Column(name = "old_value")
    private String oldValue;

    @Column(name = "new_value")
    private String newValue;

    protected TaskEventEntity() {
        // exigido pelo JPA
    }

    TaskEventEntity(TaskEvent event) {
        this.taskId = event.taskId();
        this.at = event.at();
        this.type = event.type();
        this.field = event.field();
        this.oldValue = event.oldValue();
        this.newValue = event.newValue();
    }

    TaskEvent toEvent() {
        return new TaskEvent(taskId, at, type, field, oldValue, newValue);
    }
}
