package com.taskmind.api.persistence;

import com.taskmind.api.repository.TaskEvent;
import com.taskmind.api.tenancy.TenantContext;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Linha da tabela {@code task_history}. Só se insere: o histórico não muda. */
@Entity
@Table(name = "task_history")
class TaskEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id", nullable = false)
    private int taskId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Quem fez a mudança ({@code sub} do token); nulo nas rotas antigas, sem usuário. */
    @Column(length = 255)
    private String actor;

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

    TaskEventEntity(TaskEvent event, TenantContext.Current scope) {
        this.taskId = event.taskId();
        this.organizationId = scope.organizationId();
        this.actor = scope.actor();
        this.at = event.at();
        this.type = event.type();
        this.field = event.field();
        this.oldValue = event.oldValue();
        this.newValue = event.newValue();
    }

    String getActor() {
        return actor;
    }

    TaskEvent toEvent() {
        return new TaskEvent(taskId, at, type, field, oldValue, newValue);
    }
}
