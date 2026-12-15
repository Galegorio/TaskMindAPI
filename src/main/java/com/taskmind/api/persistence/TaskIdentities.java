package com.taskmind.api.persistence;

import com.taskmind.api.repository.TaskEvent;
import com.taskmind.api.tenancy.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Identidade pública das tarefas ({@code /api/v1}): o UUID gerado pelo servidor e o {@code externalId} do cliente,
 * ligados ao id interno. Como o {@link JpaTaskRepository}, vale só para a organização do {@link TenantContext} em
 * vigor. A identidade sobrevive à exclusão da tarefa, então o histórico de uma tarefa apagada continua acessível
 * pelo UUID.
 */
@Repository
@Transactional
public class TaskIdentities {

    /**
     * @param internalId id interno (nunca sai no {@code /api/v1})
     * @param publicId   id público
     * @param externalId id do cliente; {@code null} se não informado ou se a tarefa foi excluída
     */
    public record Identity(int internalId, UUID publicId, String externalId) {
    }

    /** Entrada do histórico com o autor ({@code sub} do token; nulo nas rotas antigas). */
    public record HistoryEntry(TaskEvent event, String actor) {
    }

    /** Tentativas de achar um id interno livre (ocupado por um cliente das rotas antigas). */
    static final int MAX_ALLOCATION_ATTEMPTS = 100;

    @PersistenceContext
    private EntityManager em;

    /**
     * Reserva um id interno novo para a organização em vigor.
     *
     * @throws IllegalStateException a sequência esgotou ou só encontrou ids ocupados
     */
    public int allocate() {
        UUID org = TenantContext.organization();
        for (int attempt = 0; attempt < MAX_ALLOCATION_ATTEMPTS; attempt++) {
            int id = ((Number) em.createNativeQuery("SELECT nextval('task_internal_id_seq')").getSingleResult())
                    .intValue();
            int inserted = em.createNativeQuery("""
                            INSERT INTO task_identities (task_id, organization_id) VALUES (:id, :org)
                            ON CONFLICT (task_id) DO NOTHING""")
                    .setParameter("id", id).setParameter("org", org).executeUpdate();
            if (inserted == 1) {
                return id;
            }
        }
        throw new IllegalStateException("não foi possível reservar um id interno de tarefa");
    }

    /** Id interno da tarefa com esse UUID na organização (inclusive excluída), se houver. */
    @Transactional(readOnly = true)
    public OptionalInt internalId(UUID publicId) {
        List<?> rows = em.createNativeQuery(
                        "SELECT task_id FROM task_identities WHERE public_id = :id AND organization_id = :org")
                .setParameter("id", publicId).setParameter("org", TenantContext.organization())
                .getResultList();
        return rows.isEmpty() ? OptionalInt.empty() : OptionalInt.of(((Number) rows.get(0)).intValue());
    }

    /** Identidades dos ids internos dados que são da organização. Ids de outra organização ficam de fora. */
    @Transactional(readOnly = true)
    public Map<Integer, Identity> describe(Collection<Integer> internalIds) {
        Map<Integer, Identity> result = new HashMap<>();
        if (internalIds.isEmpty()) {
            return result;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        SELECT i.task_id, i.public_id, t.external_id
                        FROM task_identities i LEFT JOIN tasks t ON t.id = i.task_id
                        WHERE i.task_id = ANY(:ids) AND i.organization_id = :org""")
                .setParameter("ids", internalIds.stream().distinct().toArray(Integer[]::new))
                .setParameter("org", TenantContext.organization())
                .getResultList();
        for (Object[] row : rows) {
            int id = ((Number) row[0]).intValue();
            result.put(id, new Identity(id, (UUID) row[1], (String) row[2]));
        }
        return result;
    }

    /** Id interno da tarefa existente com esse {@code externalId} na organização, se houver. */
    @Transactional(readOnly = true)
    public OptionalInt byExternalId(String externalId) {
        List<Integer> ids = em.createQuery(
                        "select t.id from TaskEntity t where t.organizationId = :org and t.externalId = :ext",
                        Integer.class)
                .setParameter("org", TenantContext.organization()).setParameter("ext", externalId)
                .getResultList();
        return ids.isEmpty() ? OptionalInt.empty() : OptionalInt.of(ids.get(0));
    }

    /**
     * Grava o {@code externalId} da tarefa (que já existe, na transação corrente).
     *
     * @throws IllegalStateException a tarefa não existe na organização
     */
    public void setExternalId(int internalId, String externalId) {
        TaskEntity entity = em.find(TaskEntity.class, internalId);
        if (entity == null || !TenantContext.organization().equals(entity.getOrganizationId())) {
            throw new IllegalStateException("tarefa " + internalId + " fora da organização em vigor");
        }
        entity.setExternalId(externalId);
    }

    /** Quantas tarefas a organização tem (para a cota). */
    @Transactional(readOnly = true)
    public long countTasks() {
        return em.createQuery("select count(t) from TaskEntity t where t.organizationId = :org", Long.class)
                .setParameter("org", TenantContext.organization()).getSingleResult();
    }

    /** Histórico com autor, do mais antigo ao mais recente. */
    @Transactional(readOnly = true)
    public List<HistoryEntry> history(int internalId) {
        return em.createQuery("""
                        select e from TaskEventEntity e
                        where e.taskId = :id and e.organizationId = :org order by e.id""", TaskEventEntity.class)
                .setParameter("id", internalId).setParameter("org", TenantContext.organization())
                .getResultList().stream().map(e -> new HistoryEntry(e.toEvent(), e.getActor())).toList();
    }
}
