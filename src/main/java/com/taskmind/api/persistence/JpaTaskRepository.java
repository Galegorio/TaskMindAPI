package com.taskmind.api.persistence;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.repository.StoredTask;
import com.taskmind.api.repository.TaskRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link TaskRepository} sobre PostgreSQL, com JPA. O esquema vem das migrações Flyway ({@code db/migration}); o
 * Hibernate só o valida ({@code ddl-auto=validate}).
 *
 * <p>Cada método participa da transação de quem chama (o {@code TaskService}); chamado sem transação, abre a própria.
 * Concorrência:
 *
 * <ul>
 *   <li>edição simultânea da mesma tarefa: {@code @Version} na entidade (a segunda gravação falha com 409);
 *   <li>regras que envolvem várias tarefas: {@link #lockDependencyGraph()} usa um advisory lock transacional do
 *       PostgreSQL, que vale entre todas as instâncias da API ligadas ao mesmo banco;
 *   <li>o resto (id duplicado, chave estrangeira, faixas de valores) é barrado pelas restrições do esquema.
 * </ul>
 */
@Repository
@Transactional
public class JpaTaskRepository implements TaskRepository {

    /** Chave do advisory lock do grafo de dependências. Arbitrária, só precisa ser a mesma em todas as instâncias. */
    static final long DEPENDENCY_GRAPH_LOCK = 7_301_001L;

    private static final List<TaskStatus> OPEN = List.of(TaskStatus.PENDING, TaskStatus.IN_PROGRESS);

    @PersistenceContext
    private EntityManager em;

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredTask> findById(int id) {
        return Optional.ofNullable(em.find(TaskEntity.class, id)).map(JpaTaskRepository::toStored);
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoredTask> findAll() {
        return em.createQuery("""
                        select t from TaskEntity t left join fetch t.dependsOn
                        order by t.registrationOrder""", TaskEntity.class)
                .getResultList().stream().map(JpaTaskRepository::toStored).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoredTask> findOpen() {
        return em.createQuery("""
                        select t from TaskEntity t left join fetch t.dependsOn
                        where t.status in :open order by t.registrationOrder""", TaskEntity.class)
                .setParameter("open", OPEN)
                .getResultList().stream().map(JpaTaskRepository::toStored).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsById(int id) {
        return em.createQuery("select count(t) from TaskEntity t where t.id = :id", Long.class)
                .setParameter("id", id).getSingleResult() > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Integer> findDependentIds(int id) {
        return em.createQuery("""
                        select t.id from TaskEntity t join t.dependsOn d
                        where d = :id order by t.registrationOrder""", Integer.class)
                .setParameter("id", id).getResultList();
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Integer> findCompletedIds(Collection<Integer> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(em.createQuery(
                        "select t.id from TaskEntity t where t.id in :ids and t.status = :completed", Integer.class)
                .setParameter("ids", ids)
                .setParameter("completed", TaskStatus.COMPLETED)
                .getResultList());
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
                            SELECT t.id FROM tasks t WHERE t.id IN (:roots)
                            UNION
                            SELECT d.depends_on_id FROM task_dependencies d JOIN reach r ON d.task_id = r.id
                        )
                        SELECT r.id, d.depends_on_id
                        FROM reach r LEFT JOIN task_dependencies d ON d.task_id = r.id
                        ORDER BY r.id, d.position""")
                .setParameter("roots", roots)
                .getResultList();
        for (Object[] row : rows) {
            Set<Integer> deps = closure.computeIfAbsent(((Number) row[0]).intValue(), k -> new LinkedHashSet<>());
            if (row[1] != null) {
                deps.add(((Number) row[1]).intValue());
            }
        }
        return closure;
    }

    @Override
    public void save(StoredTask stored) {
        if (stored == null) {
            throw new IllegalArgumentException("a tarefa a salvar não pode ser nula");
        }
        Task task = stored.task();
        TaskEntity entity = em.find(TaskEntity.class, task.id());
        boolean isNew = entity == null;
        if (isNew) {
            entity = new TaskEntity(task.id());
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

    @Override
    public boolean deleteById(int id) {
        TaskEntity entity = em.find(TaskEntity.class, id);
        if (entity == null) {
            return false;
        }
        em.remove(entity);
        return true;
    }

    /** {@code pg_advisory_xact_lock}: espera o lock e o solta sozinho no commit ou rollback. */
    @Override
    public void lockDependencyGraph() {
        em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(:key)")
                .setParameter("key", DEPENDENCY_GRAPH_LOCK)
                .getSingleResult();
    }

    private static StoredTask toStored(TaskEntity e) {
        Task task = new Task(e.getId(), e.getTitle(), e.getPriority(), e.getStatus());
        return new StoredTask(task, e.getDescription(), e.getCreatedAt(), e.getUpdatedAt(), e.getDueAt(),
                e.getCompletedAt(), new LinkedHashSet<>(e.getDependsOn()));
    }
}
