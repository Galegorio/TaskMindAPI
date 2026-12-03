package com.taskmind.api.domain.dependency;

import com.taskmind.api.domain.exception.CircularDependencyException;
import com.taskmind.api.domain.exception.InvalidDependencyException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Grafo dirigido de dependências entre tarefas. Imutável e sem dependências de framework.
 *
 * <p>Convenção: {@code dependenciesOf(A)} contém as tarefas que precisam estar concluídas antes de A. Em outras
 * palavras, há uma aresta B → A para cada "A depende de B".
 *
 * <p>Complexidade: construção, {@link #executionOrder()}, {@link #blockedTasks} e {@link #validateNewDependency}
 * são O(V+E); {@link #pendingBlockers} é O(grau da tarefa) e {@link #releasedBy} é O(soma das dependências dos
 * dependentes diretos). Os conjuntos {@code completed} precisam ter {@code contains} O(1) (ex.: {@link HashSet}).
 *
 * @param <ID> tipo do identificador (precisa de {@code equals}/{@code hashCode}; a ordem de inserção é preservada)
 */
public final class DependencyGraph<ID> {

    /** tarefa -> suas dependências (prerequisitos), na ordem de inserção. */
    private final Map<ID, Set<ID>> dependencies;
    /** tarefa -> quem depende dela diretamente. */
    private final Map<ID, Set<ID>> dependents;

    private DependencyGraph(Map<ID, Set<ID>> dependencies, Map<ID, Set<ID>> dependents) {
        this.dependencies = dependencies;
        this.dependents = dependents;
    }

    /**
     * Monta o grafo validando cada aresta. Não verifica ciclos aqui (use {@link #executionOrder()}), para que um
     * grafo cíclico possa ser construído e o ciclo explicado.
     *
     * @param dependenciesByTask todas as tarefas como chaves, cada uma com a lista dos IDs de que depende
     * @throws InvalidDependencyException se houver autodependência, dependência repetida, ID inexistente ou nulo
     */
    public static <ID> DependencyGraph<ID> of(Map<ID, ? extends Collection<ID>> dependenciesByTask) {
        Objects.requireNonNull(dependenciesByTask, "o mapa de dependências não pode ser nulo");
        Map<ID, Set<ID>> deps = new LinkedHashMap<>();
        Map<ID, Set<ID>> rev = new LinkedHashMap<>();
        for (ID id : dependenciesByTask.keySet()) {
            if (id == null) {
                throw InvalidDependencyException.nullValue("há uma tarefa com id nulo");
            }
            deps.put(id, new LinkedHashSet<>());
            rev.put(id, new LinkedHashSet<>());
        }
        for (Map.Entry<ID, ? extends Collection<ID>> e : dependenciesByTask.entrySet()) {
            ID task = e.getKey();
            Collection<ID> wanted = e.getValue();
            if (wanted == null) {
                throw InvalidDependencyException.nullValue("a lista de dependências de " + task + " é nula");
            }
            for (ID dep : wanted) {
                if (dep == null) {
                    throw InvalidDependencyException.nullValue(task + " tem uma dependência nula");
                }
                checkEdge(task, dep, deps.keySet());
                if (!deps.get(task).add(dep)) {
                    throw InvalidDependencyException.declaredTwice(task, dep);
                }
                rev.get(dep).add(task);
            }
        }
        return new DependencyGraph<>(freeze(deps), freeze(rev));
    }

    /** Regras comuns a toda aresta "{@code task} depende de {@code dep}": sem autodependência e sem ID inexistente. */
    private static <ID> void checkEdge(ID task, ID dep, Set<ID> known) {
        if (dep.equals(task)) {
            throw InvalidDependencyException.selfDependency(task);
        }
        if (!known.contains(task)) {
            throw InvalidDependencyException.unknownTask(task);
        }
        if (!known.contains(dep)) {
            throw InvalidDependencyException.unknownDependency(task, dep);
        }
    }

    private static <ID> List<String> labels(List<ID> ids) {
        List<String> out = new ArrayList<>(ids.size());
        for (ID id : ids) {
            out.add(String.valueOf(id));
        }
        return out;
    }

    private static <K> Map<K, Set<K>> freeze(Map<K, Set<K>> m) {
        Map<K, Set<K>> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(k, Collections.unmodifiableSet(v)));
        return Collections.unmodifiableMap(out);
    }

    /** Todas as tarefas do grafo, na ordem de inserção. */
    public Set<ID> tasks() {
        return dependencies.keySet();
    }

    /** Dependências diretas de {@code task}. */
    public Set<ID> dependenciesOf(ID task) {
        return require(task, dependencies);
    }

    /** Quem depende diretamente de {@code task}. */
    public Set<ID> dependentsOf(ID task) {
        return require(task, dependents);
    }

    private Set<ID> require(ID task, Map<ID, Set<ID>> map) {
        Set<ID> s = map.get(task);
        if (s == null) {
            throw InvalidDependencyException.unknownTask(task);
        }
        return s;
    }

    /**
     * Ordem válida de execução (dependências antes de quem depende delas), pelo algoritmo de Kahn. Entre tarefas
     * igualmente prontas vale a ordem de inserção, então o resultado é determinístico.
     *
     * @throws CircularDependencyException se houver ciclo; a exceção traz o caminho do ciclo
     */
    public List<ID> executionOrder() {
        Map<ID, Integer> remaining = new HashMap<>();
        Deque<ID> ready = new ArrayDeque<>();
        for (Map.Entry<ID, Set<ID>> e : dependencies.entrySet()) {
            remaining.put(e.getKey(), e.getValue().size());
            if (e.getValue().isEmpty()) {
                ready.add(e.getKey());
            }
        }
        List<ID> order = new ArrayList<>(dependencies.size());
        while (!ready.isEmpty()) {
            ID id = ready.poll();
            order.add(id);
            for (ID next : dependents.get(id)) {
                if (remaining.merge(next, -1, Integer::sum) == 0) {
                    ready.add(next);
                }
            }
        }
        if (order.size() < dependencies.size()) {
            throw new CircularDependencyException(extractCycle(new HashSet<>(order)));
        }
        return Collections.unmodifiableList(order);
    }

    /**
     * Com as tarefas já ordenadas fora, sobram só nós que dependem de algum outro nó que sobrou. Seguir sempre uma
     * dependência que sobrou tem de repetir um nó em no máximo V passos: o trecho entre as duas visitas é um ciclo.
     */
    private List<String> extractCycle(Set<ID> done) {
        ID start = null;
        for (ID id : dependencies.keySet()) {
            if (!done.contains(id)) {
                start = id;
                break;
            }
        }
        Map<ID, Integer> position = new HashMap<>();
        List<ID> path = new ArrayList<>();
        ID current = start;
        while (!position.containsKey(current)) {
            position.put(current, path.size());
            path.add(current);
            ID next = null;
            for (ID dep : dependencies.get(current)) {
                if (!done.contains(dep)) {
                    next = dep;
                    break;
                }
            }
            current = next;
        }
        List<ID> cycle = new ArrayList<>(path.subList(position.get(current), path.size()));
        cycle.add(current);
        return labels(cycle);
    }

    /**
     * Dependências de {@code task} que ainda não foram concluídas. Vazio significa que a tarefa não está bloqueada.
     */
    public Set<ID> pendingBlockers(ID task, Set<ID> completed) {
        Objects.requireNonNull(completed, "o conjunto de concluídas não pode ser nulo");
        Set<ID> blockers = new LinkedHashSet<>();
        for (ID dep : dependenciesOf(task)) {
            if (!completed.contains(dep)) {
                blockers.add(dep);
            }
        }
        return Collections.unmodifiableSet(blockers);
    }

    /** Tarefas ainda não concluídas que têm alguma dependência não concluída. */
    public Set<ID> blockedTasks(Set<ID> completed) {
        Objects.requireNonNull(completed, "o conjunto de concluídas não pode ser nulo");
        Set<ID> blocked = new LinkedHashSet<>();
        for (ID id : dependencies.keySet()) {
            if (!completed.contains(id) && !pendingBlockers(id, completed).isEmpty()) {
                blocked.add(id);
            }
        }
        return Collections.unmodifiableSet(blocked);
    }

    /**
     * Dependentes diretos de {@code justCompleted} que ficam livres com essa conclusão, ou seja, que não tinham
     * nenhum outro bloqueio. {@code completed} deve incluir {@code justCompleted}.
     */
    public Set<ID> releasedBy(ID justCompleted, Set<ID> completed) {
        Objects.requireNonNull(completed, "o conjunto de concluídas não pode ser nulo");
        Set<ID> released = new LinkedHashSet<>();
        for (ID dependent : dependentsOf(justCompleted)) {
            if (!completed.contains(dependent) && pendingBlockers(dependent, completed).isEmpty()) {
                released.add(dependent);
            }
        }
        return Collections.unmodifiableSet(released);
    }

    /**
     * Validação para adicionar "{@code task} depende de {@code dependency}" a um grafo já existente.
     *
     * @throws InvalidDependencyException    autodependência, duplicata ou tarefa inexistente
     * @throws CircularDependencyException   se a nova aresta fecharia um ciclo (com o caminho resultante)
     */
    public void validateNewDependency(ID task, ID dependency) {
        if (task == null || dependency == null) {
            throw InvalidDependencyException.nullValue("tarefa e dependência não podem ser nulas");
        }
        checkEdge(task, dependency, dependencies.keySet());
        if (dependencies.get(task).contains(dependency)) {
            throw InvalidDependencyException.alreadyDependsOn(task, dependency);
        }
        List<ID> back = pathOfDependencies(dependency, task);
        if (back != null) {
            List<ID> cycle = new ArrayList<>(back.size() + 1);
            cycle.add(task);
            cycle.addAll(back);
            throw new CircularDependencyException(labels(cycle));
        }
    }

    /**
     * Caminho de {@code from} até {@code to} seguindo dependências (busca em largura, iterativa), incluindo as
     * duas pontas, ou {@code null} se {@code to} não for alcançável.
     */
    private List<ID> pathOfDependencies(ID from, ID to) {
        Map<ID, ID> parent = new HashMap<>();
        Deque<ID> queue = new ArrayDeque<>();
        parent.put(from, null);
        queue.add(from);
        while (!queue.isEmpty()) {
            ID id = queue.poll();
            if (id.equals(to)) {
                List<ID> path = new ArrayList<>();
                for (ID p = id; p != null; p = parent.get(p)) {
                    path.add(p);
                }
                Collections.reverse(path);
                return path;
            }
            for (ID dep : dependencies.get(id)) {
                if (!parent.containsKey(dep)) {
                    parent.put(dep, id);
                    queue.add(dep);
                }
            }
        }
        return null;
    }
}
