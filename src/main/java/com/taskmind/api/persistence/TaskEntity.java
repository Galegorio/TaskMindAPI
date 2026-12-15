package com.taskmind.api.persistence;

import com.taskmind.api.domain.enums.TaskStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Linha da tabela {@code tasks} (esquema em {@code db/migration}). Só a camada de persistência a conhece: o resto
 * da aplicação usa {@link com.taskmind.api.repository.StoredTask}, e a conversão fica em {@link JpaTaskRepository}.
 * Mutável por exigência do JPA; as regras de consistência moram no domínio e nas restrições do banco.
 */
@Entity
@Table(name = "tasks")
class TaskEntity {

    @Id
    private Integer id;

    /** Dona da tarefa; nunca muda. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador do sistema de origem do cliente, único na organização (só no /api/v1). */
    @Column(name = "external_id", length = 100)
    private String externalId;

    /** Preenchida pelo banco (identity); usada só para ordenar. */
    @Column(name = "registration_order", insertable = false, updatable = false)
    private Long registrationOrder;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false)
    private int priority;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TaskStatus status;

    @Column(length = 2000)
    private String description;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "due_at")
    private Instant dueAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    /** {@code null} até a primeira gravação: é assim que o JPA distingue inserção de atualização. */
    @Version
    private Long version;

    @ElementCollection
    @CollectionTable(name = "task_dependencies", joinColumns = @JoinColumn(name = "task_id"))
    @OrderColumn(name = "position")
    @Column(name = "depends_on_id", nullable = false)
    private List<Integer> dependsOn = new ArrayList<>();

    protected TaskEntity() {
        // exigido pelo JPA
    }

    TaskEntity(int id, UUID organizationId) {
        this.id = id;
        this.organizationId = organizationId;
    }

    Integer getId() {
        return id;
    }

    UUID getOrganizationId() {
        return organizationId;
    }

    String getExternalId() {
        return externalId;
    }

    void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    String getTitle() {
        return title;
    }

    void setTitle(String title) {
        this.title = title;
    }

    int getPriority() {
        return priority;
    }

    void setPriority(int priority) {
        this.priority = priority;
    }

    TaskStatus getStatus() {
        return status;
    }

    void setStatus(TaskStatus status) {
        this.status = status;
    }

    String getDescription() {
        return description;
    }

    void setDescription(String description) {
        this.description = description;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }

    void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    Instant getDueAt() {
        return dueAt;
    }

    void setDueAt(Instant dueAt) {
        this.dueAt = dueAt;
    }

    Instant getCompletedAt() {
        return completedAt;
    }

    void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    /** A lista gerenciada pelo Hibernate: altere-a no lugar, não a substitua. */
    List<Integer> getDependsOn() {
        return dependsOn;
    }
}
