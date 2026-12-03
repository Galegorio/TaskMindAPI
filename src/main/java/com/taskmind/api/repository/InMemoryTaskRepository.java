package com.taskmind.api.repository;

import com.taskmind.api.domain.enums.TaskStatus;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Repositório em memória. <b>Não é usado pela aplicação</b>, que exige PostgreSQL ({@code JpaTaskRepository}): serve
 * a testes rápidos do serviço (sem banco nem Docker) e como implementação de referência do contrato.
 *
 * <p>Cada operação é thread-safe por si, mas não há transações: {@link #lockDependencyGraph()} não faz nada, então
 * operações compostas do serviço não são atômicas aqui. Concorrência real é testada contra o PostgreSQL.
 */
public class InMemoryTaskRepository implements TaskRepository {

    /** {@link LinkedHashMap}: guarda a ordem de cadastro, que o contrato exige. */
    private final Map<Integer, StoredTask> tasks = new LinkedHashMap<>();
    private final List<TaskEvent> history = new ArrayList<>();

    @Override
    public synchronized Optional<StoredTask> findById(int id) {
        return Optional.ofNullable(tasks.get(id));
    }

    @Override
    public synchronized List<StoredTask> findAll() {
        return List.copyOf(tasks.values());
    }

    @Override
    public synchronized List<StoredTask> findOpen() {
        return tasks.values().stream().filter(s -> !s.task().status().isClosed()).toList();
    }

    @Override
    public synchronized List<StoredTask> find(TaskFilter filter, int offset, int limit) {
        return tasks.values().stream().filter(filter::matches).skip(offset).limit(limit).toList();
    }

    @Override
    public synchronized long count(TaskFilter filter) {
        return tasks.values().stream().filter(filter::matches).count();
    }

    @Override
    public synchronized void appendHistory(List<TaskEvent> events) {
        history.addAll(events);
    }

    @Override
    public synchronized List<TaskEvent> findHistory(int taskId) {
        return history.stream().filter(e -> e.taskId() == taskId).toList();
    }

    @Override
    public synchronized boolean existsById(int id) {
        return tasks.containsKey(id);
    }

    @Override
    public synchronized List<Integer> findDependentIds(int id) {
        return tasks.values().stream().filter(s -> s.dependsOn().contains(id)).map(s -> s.task().id()).toList();
    }

    @Override
    public synchronized Set<Integer> findCompletedIds(Collection<Integer> ids) {
        Set<Integer> completed = new HashSet<>();
        for (Integer id : ids) {
            StoredTask s = tasks.get(id);
            if (s != null && s.task().status() == TaskStatus.COMPLETED) {
                completed.add(id);
            }
        }
        return Set.copyOf(completed);
    }

    @Override
    public synchronized Map<Integer, Set<Integer>> findDependencyClosure(Collection<Integer> roots) {
        Map<Integer, Set<Integer>> closure = new LinkedHashMap<>();
        Deque<Integer> queue = new ArrayDeque<>();
        for (Integer root : roots) {
            if (tasks.containsKey(root)) {
                queue.add(root);
            }
        }
        while (!queue.isEmpty()) {
            int id = queue.poll();
            if (closure.containsKey(id)) {
                continue;
            }
            Set<Integer> deps = tasks.get(id).dependsOn();
            closure.put(id, deps);
            queue.addAll(deps);
        }
        return closure;
    }

    /** @throws IllegalArgumentException {@code stored} nulo */
    @Override
    public synchronized void save(StoredTask stored) {
        if (stored == null) {
            throw new IllegalArgumentException("a tarefa a salvar não pode ser nula");
        }
        tasks.put(stored.task().id(), stored); // chave existente: LinkedHashMap mantém a posição
    }

    @Override
    public synchronized boolean deleteById(int id) {
        return tasks.remove(id) != null;
    }

    /** Sem transações, não há o que travar. */
    @Override
    public void lockDependencyGraph() {
        // intencionalmente vazio
    }
}
