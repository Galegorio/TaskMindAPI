package com.taskmind.api.persistence;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.DuplicateTaskException;
import com.taskmind.api.repository.StoredTask;
import com.taskmind.api.repository.TaskEvent;
import com.taskmind.api.repository.TaskFilter;
import com.taskmind.api.repository.TaskRepository;
import com.taskmind.api.tenancy.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link TaskRepository} sobre PostgreSQL, com JPA. O esquema vem das migrações Flyway ({@code db/migration}); o
 * Hibernate só o valida ({@code ddl-auto=validate}).
 *
 * <p><b>Organização:</b> toda leitura e escrita vale só para a organização do {@link TenantContext} em vigor; fora de
 * um escopo, o método falha ({@link IllegalStateException}). Uma tarefa de outra organização é, para este repositório,
 * inexistente; e um id interno pertence a uma única organização para sempre ({@code task_identities}).
 *
 * <p>Cada método participa da transação de quem chama (o {@code TaskService}); chamado sem transação, abre a própria.
 * Concorrência:
 *
 * <ul>
 *   <li>edição simultânea da mesma tarefa: {@code @Version} na entidade (a segunda gravação falha com 409);
 *   <li>regras que envolvem várias tarefas: {@link #lockDependencyGraph()} usa um advisory lock transacional do
 *       PostgreSQL, por organização, que vale entre todas as instâncias da API ligadas ao mesmo banco;
 *   <li>o resto (id duplicado, chave estrangeira, faixas de valores) é barrado pelas restrições do esquema.
 * </ul>
 */
@Repository
@Transactional
public class JpaTaskRepository implements TaskRepository {

    /**
     * Primeira metade da chave do advisory lock do grafo de dependências (a segunda é a organização). Arbitrária, só
     * precisa ser a mesma em todas as instâncias.
     */
    static final int DEPENDENCY_GRAPH_LOCK = 7_301_001;

    private static final List<TaskStatus> OPEN = List.of(TaskStatus.PENDING, TaskStatus.IN_PROGRESS);

    @PersistenceContext
    private EntityManager em;

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredTask> findById(int id) {
        return find(id).map(JpaTaskRepository::toStored);
    }

    /** A entidade, se existir e for da organização em vigor. */
    private Optional<TaskEntity> find(int id) {
        UUID org = TenantContext.organization();
        return Optional.ofNullable(em.find(TaskEntity.class, id)).filter(e -> org.equals(e.getOrganizationId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoredTask> findAll() {
        return em.createQuery("""
                        select t from TaskEntity t left join fetch t.dependsOn
                        where t.organizationId = :org order by t.registrationOrder""", TaskEntity.class)
                .setParameter("org", TenantContext.organization())
                .getResultList().stream().map(JpaTaskRepository::toStored).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoredTask> findOpen() {
        return em.createQuery("""
                        select t from TaskEntity t left join fetch t.dependsOn
                        where t.organizationId = :org and t.status in :open
                        order by t.registrationOrder""", TaskEntity.class)
                .setParameter("org", TenantContext.organization())
                .setParameter("open", OPEN)
                .getResultList().stream().map(JpaTaskRepository::toStored).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoredTask> find(TaskFilter filter, int offset, int limit) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<TaskEntity> query = cb.createQuery(TaskEntity.class);
        Root<TaskEntity> task = query.from(TaskEntity.class);
        query.select(task).where(conditions(filter, cb, task)).orderBy(cb.asc(task.get("registrationOrder")));
        return em.createQuery(query).setFirstResult(offset).setMaxResults(limit)
                .getResultList().stream().map(JpaTaskRepository::toStored).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long count(TaskFilter filter) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> query = cb.createQuery(Long.class);
        Root<TaskEntity> task = query.from(TaskEntity.class);
        query.select(cb.count(task)).where(conditions(filter, cb, task));
        return em.createQuery(query).getSingleResult();
    }

    private static Predicate[] conditions(TaskFilter filter, CriteriaBuilder cb, Root<TaskEntity> task) {
        List<Predicate> conditions = new ArrayList<>();
        conditions.add(cb.equal(task.get("organizationId"), TenantContext.organization()));
        if (filter.status() != null) {
            conditions.add(cb.equal(task.get("status"), filter.status()));
        }
        if (filter.priority() != null) {
            conditions.add(cb.equal(task.get("priority"), filter.priority()));
        }
        if (filter.dueBefore() != null) {
            conditions.add(cb.lessThan(task.get("dueAt"), filter.dueBefore()));
        }
        return conditions.toArray(Predicate[]::new);
    }

    /** O id de cada tarefa citada fica (ou já era) da organização em vigor; de outra organização, recusa. */
    @Override
    public void appendHistory(List<TaskEvent> events) {
        TenantContext.Current scope = TenantContext.require();
        events.stream().map(TaskEvent::taskId).distinct().forEach(id -> claimIdentity(id, scope.organizationId()));
        events.forEach(e -> em.persist(new TaskEventEntity(e, scope)));
    }

    @Override
    @Transactional(readOnly = true)
    public List<TaskEvent> findHistory(int taskId) {
        return em.createQuery("""
                        select e from TaskEventEntity e
                        where e.taskId = :id and e.organizationId = :org order by e.id""", TaskEventEntity.class)
                .setParameter("id", taskId)
                .setParameter("org", TenantContext.organization())
                .getResultList().stream().map(TaskEventEntity::toEvent).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsById(int id) {
        return em.createQuery("select count(t) from TaskEntity t where t.id = :id and t.organizationId = :org",
                        Long.class)
                .setParameter("id", id).setParameter("org", TenantContext.organization())
                .getSingleResult() > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Integer> findDependentIds(int id) {
        return em.createQuery("""
                        select t.id from TaskEntity t join t.dependsOn d
                        where d = :id and t.organizationId = :org order by t.registrationOrder""", Integer.class)
                .setParameter("id", id).setParameter("org", TenantContext.organization()).getResultList();
    }

    /** Os ids vão num único parâmetro (array): com {@code IN}, o PostgreSQL recusa mais de 65.535. */
    @Override
    @Transactional(readOnly = true)
    public Set<Integer> findCompletedIds(Collection<Integer> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        @SuppressWarnings("unchecked")
        List<Integer> completed = em.createNativeQuery(
                        "SELECT id FROM tasks WHERE id = ANY(:ids) AND organization_id = :org AND status = 'COMPLETED'",
                        Integer.class)
                .setParameter("ids", ids.toArray(Integer[]::new))
                .setParameter("org", TenantContext.organization())
                .getResultList();
        return Set.copyOf(completed);
    }

    /**
     * Uma consulta recursiva: parte das raízes existentes e segue {@code task_dependencies}. {@code UNION} (e não
     * {@code UNION ALL}) descarta nós já visitados, então termina mesmo se o banco tivesse um ciclo.
     */
    @Override
    @Transactional(readOnly = true)
    public Map<Integer, Set<Integer>> findDependencyClosure(Collection<Integer> roots) {
        Map<Integer, Set<Integer>> closure = new LinkedHashMap<>();
        if (roots.isEmpty()) {
            return closure;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        WITH RECURSIVE reach(id) AS (
                            SELECT t.id FROM tasks t WHERE t.id IN (:roots) AND t.organization_id = :org
                            UNION
                            SELECT d.depends_on_id FROM task_dependencies d JOIN reach r ON d.task_id = r.id
                        )
                        SELECT r.id, d.depends_on_id
                        FROM reach r LEFT JOIN task_dependencies d ON d.task_id = r.id
                        ORDER BY r.id, d.position""")
                .setParameter("roots", roots)
                .setParameter("org", TenantContext.organization())
                .getResultList();
        for (Object[] row : rows) {
            Set<Integer> deps = closure.computeIfAbsent(((Number) row[0]).intValue(), k -> new LinkedHashSet<>());
            if (row[1] != null) {
                deps.add(((Number) row[1]).intValue());
            }
        }
        return closure;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Uma tarefa nova toma posse do id na organização em vigor ({@code task_identities}); um id que já pertence a
     * outra organização, mesmo de tarefa excluída, é recusado.
     *
     * @throws DuplicateTaskException o id pertence a outra organização
     */
    @Override
    public void save(StoredTask stored) {
        if (stored == null) {
            throw new IllegalArgumentException("a tarefa a salvar não pode ser nula");
        }
        Task task = stored.task();
        UUID org = TenantContext.organization();
        TaskEntity entity = em.find(TaskEntity.class, task.id());
        boolean isNew = entity == null;
        if (isNew) {
            claimIdentity(task.id(), org);
            entity = new TaskEntity(task.id(), org);
        } else if (!org.equals(entity.getOrganizationId())) {
            throw new DuplicateTaskException(task.id());
        }
        entity.setTitle(task.title());
        entity.setPriority(task.priority());
        entity.setStatus(task.status());
        entity.setDescription(stored.description());
        entity.setCreatedAt(stored.createdAt());
        entity.setUpdatedAt(stored.updatedAt());
        entity.setDueAt(stored.dueAt());
        entity.setCompletedAt(stored.completedAt());
        List<Integer> deps = entity.getDependsOn();
        if (!deps.equals(List.copyOf(stored.dependsOn()))) {
            deps.clear();
            deps.addAll(stored.dependsOn());
        }
        if (isNew) {
            em.persist(entity);
        }
    }

    /** Registra que o id é da organização; se ele já tiver dona e for outra, recusa. */
    private void claimIdentity(int id, UUID org) {
        em.createNativeQuery("""
                        INSERT INTO task_identities (task_id, organization_id) VALUES (:id, :org)
                        ON CONFLICT (task_id) DO NOTHING""")
                .setParameter("id", id).setParameter("org", org).executeUpdate();
        // com Row-Level Security, o id de outra organização nem aparece: lista vazia também é "de outra"
        List<?> owner = em.createNativeQuery("SELECT organization_id FROM task_identities WHERE task_id = :id",
                        UUID.class)
                .setParameter("id", id).getResultList();
        if (!owner.equals(List.of(org))) {
            throw new DuplicateTaskException(id);
        }
    }

    @Override
    public boolean deleteById(int id) {
        Optional<TaskEntity> entity = find(id);
        entity.ifPresent(em::remove);
        return entity.isPresent();
    }

    /**
     * {@code pg_advisory_xact_lock(chave, organização)}: espera o lock e o solta sozinho no commit ou rollback.
     * Organizações diferentes não esperam umas pelas outras.
     */
    @Override
    public void lockDependencyGraph() {
        em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(:key, hashtext(:org))")
                .setParameter("key", DEPENDENCY_GRAPH_LOCK)
                .setParameter("org", TenantContext.organization().toString())
                .getSingleResult();
    }

    private static StoredTask toStored(TaskEntity e) {
        Task task = new Task(e.getId(), e.getTitle(), e.getPriority(), e.getStatus());
        return new StoredTask(task, e.getDescription(), e.getCreatedAt(), e.getUpdatedAt(), e.getDueAt(),
                e.getCompletedAt(), new LinkedHashSet<>(e.getDependsOn()));
    }
}
