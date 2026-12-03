package com.taskmind.api.repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Armazenamento de tarefas. O serviço depende desta interface, não de como os dados são guardados. A aplicação usa
 * a implementação PostgreSQL ({@code JpaTaskRepository}); a em memória serve a testes rápidos e de referência.
 *
 * <p>Contrato de toda implementação:
 *
 * <ul>
 *   <li>listas voltam como cópias imutáveis, na <b>ordem de cadastro</b>;
 *   <li>{@link #save} substitui uma tarefa existente mantendo a posição dela nessa ordem;
 *   <li>as consultas específicas ({@link #findOpen}, {@link #findDependentIds}, {@link #findCompletedIds},
 *       {@link #findDependencyClosure}) existem para o serviço não varrer todas as tarefas: com banco, cada uma é
 *       uma consulta com índice;
 *   <li>a consistência de cada registro é garantida por {@link StoredTask}; a de regras que envolvem várias tarefas
 *       (ciclos, dependentes), pelo serviço, que as serializa com {@link #lockDependencyGraph()}.
 * </ul>
 *
 * <p>O contrato é verificado pelo {@code TaskRepositoryContractTest}: uma implementação nova deve estender esse
 * teste.
 */
public interface TaskRepository {

    /** A tarefa com esse id, ou vazio se não existe. */
    Optional<StoredTask> findById(int id);

    /** Todas as tarefas, na ordem de cadastro. */
    List<StoredTask> findAll();

    /** Tarefas abertas ({@code PENDING} ou {@code IN_PROGRESS}), na ordem de cadastro. */
    List<StoredTask> findOpen();

    /** Até {@code limit} tarefas que passam no filtro, a partir da posição {@code offset}, na ordem de cadastro. */
    List<StoredTask> find(TaskFilter filter, int offset, int limit);

    /** Quantas tarefas passam no filtro. */
    long count(TaskFilter filter);

    /** Acrescenta entradas ao histórico, na transação corrente. */
    void appendHistory(List<TaskEvent> events);

    /** Histórico da tarefa, do mais antigo ao mais recente (continua disponível depois da exclusão). */
    List<TaskEvent> findHistory(int taskId);

    /** Se existe tarefa com esse id. */
    boolean existsById(int id);

    /** IDs das tarefas que dependem diretamente de {@code id}, na ordem de cadastro delas. */
    List<Integer> findDependentIds(int id);

    /** Os IDs de {@code ids} cujas tarefas existem e estão {@code COMPLETED}. */
    Set<Integer> findCompletedIds(Collection<Integer> ids);

    /**
     * Fechamento do grafo a partir de {@code roots}: as raízes que existem e toda tarefa alcançável seguindo
     * dependências, cada uma com as próprias dependências (na ordem declarada). Toda dependência citada também é
     * chave, então o resultado alimenta {@code DependencyGraph.of} direto. É o bastante para validar uma aresta
     * nova: um ciclo criado por ela só pode passar por tarefas alcançáveis a partir das duas pontas.
     */
    Map<Integer, Set<Integer>> findDependencyClosure(Collection<Integer> roots);

    /**
     * Insere ou substitui, pelo id da tarefa. Substituir mantém a posição na ordem de cadastro.
     *
     * @throws IllegalArgumentException {@code stored} nulo (num {@code @Repository} do Spring, como causa de um
     *                                  {@code InvalidDataAccessApiUsageException})
     */
    void save(StoredTask stored);

    /** @return {@code true} se havia uma tarefa com esse id */
    boolean deleteById(int id);

    /**
     * Exclusão mútua para operações que validam regras envolvendo várias tarefas (ciclo, dependentes, conclusão e
     * reabertura). Vale até o fim da transação corrente e, na implementação persistente, entre instâncias da API.
     * Na implementação em memória não faz nada (ela não é usada com concorrência).
     */
    void lockDependencyGraph();
}
