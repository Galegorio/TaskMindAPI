package com.taskmind.api.service;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.dependency.DependencyGraph;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.DependencyNotFoundException;
import com.taskmind.api.domain.exception.DuplicateTaskException;
import com.taskmind.api.domain.exception.InvalidDependencyException;
import com.taskmind.api.domain.exception.InvalidTaskTransitionException;
import com.taskmind.api.domain.exception.TaskChangedException;
import com.taskmind.api.domain.exception.TaskHasDependentsException;
import com.taskmind.api.domain.exception.TaskNotFoundException;
import com.taskmind.api.domain.prioritization.BasicPriorityStrategy;
import com.taskmind.api.domain.prioritization.ContextualPriorityStrategy;
import com.taskmind.api.domain.prioritization.DeadlinePriorityStrategy;
import com.taskmind.api.domain.prioritization.PrioritizationStrategy;
import com.taskmind.api.domain.prioritization.RankableTask;
import com.taskmind.api.domain.prioritization.Urgency;
import com.taskmind.api.repository.InMemoryTaskRepository;
import com.taskmind.api.repository.StoredTask;
import com.taskmind.api.repository.TaskEvent;
import com.taskmind.api.repository.TaskFilter;
import com.taskmind.api.repository.TaskRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Casos de uso: cadastro, edição, exclusão, estados, dependências e filas (pendentes, urgentes e atrasadas). As
 * regras ficam no domínio ({@link TaskStatus}, {@link DependencyGraph}, estratégias de priorização); aqui só se
 * coordenam. O armazenamento é um {@link TaskRepository}.
 *
 * <p>Concorrência, válida também com várias instâncias da API no mesmo banco:
 *
 * <ul>
 *   <li>cada caso de uso roda numa transação ({@code @Transactional}; consultas em modo só leitura);
 *   <li>operações que validam regras envolvendo várias tarefas (dependência nova, mudança de estado, exclusão)
 *       começam por {@link TaskRepository#lockDependencyGraph()}, que as serializa até o commit;
 *   <li>edições simples (PATCH) não travam nada: o controle otimista ({@code @Version}) recusa a segunda de duas
 *       gravações simultâneas da mesma tarefa;
 *   <li>as restrições do banco são a última linha de defesa (id duplicado, chaves estrangeiras, faixas).
 * </ul>
 *
 * <p>Nenhuma operação varre todas as tarefas, exceto a listagem: o repositório oferece consultas específicas
 * (abertas, dependentes, concluídas entre um conjunto, fechamento do grafo).
 *
 * <p>O bloqueio é recalculado a cada consulta a partir das dependências e dos estados atuais, então concluir uma
 * tarefa libera as dependentes sem nenhuma atualização extra. Dependência de tarefa cancelada continua
 * bloqueando: só uma tarefa COMPLETED libera quem depende dela. A regra de bloqueio está num lugar só
 * ({@link #isBlocked}).
 *
 * <p>Invariante: <b>uma tarefa concluída nunca tem pré-requisito em aberto</b>. Concluir exige as dependências
 * concluídas; uma tarefa encerrada não ganha dependências novas; e não se reabre uma tarefa da qual dependem tarefas
 * concluídas (reabra-as antes, de cima para baixo).
 */
@Service
@Transactional
public class TaskService {

    /** Maior página da listagem. */
    public static final int MAX_PAGE_SIZE = 500;

    private static final Predicate<TaskView> ANY_VERSION = v -> true;

    private final TaskRepository repository;
    private final Clock clock;

    /** Usa repositório em memória e o relógio do sistema (útil em testes e sem Spring). */
    public TaskService() {
        this(new InMemoryTaskRepository(), Clock.systemUTC());
    }

    /** Repositório dado e relógio do sistema. */
    public TaskService(TaskRepository repository) {
        this(repository, Clock.systemUTC());
    }

    /** Usado pelo Spring, com o relógio único da aplicação; nos testes, permite fixar o relógio. */
    @Autowired
    public TaskService(TaskRepository repository, Clock clock) {
        if (repository == null || clock == null) {
            throw new IllegalArgumentException("repositório e relógio são obrigatórios");
        }
        this.repository = repository;
        this.clock = clock;
    }

    // ---------- cadastro e consulta ----------

    /**
     * Cadastra a tarefa com descrição e prazo opcionais.
     *
     * @throws DuplicateTaskException id já cadastrado
     */
    public TaskView create(Task task, String description, Instant dueAt) {
        if (repository.existsById(task.id())) {
            throw new DuplicateTaskException(task.id());
        }
        Instant now = clock.instant();
        Instant completedAt = task.status() == TaskStatus.COMPLETED ? now : null;
        StoredTask stored = new StoredTask(task, description, now, now, dueAt, completedAt, Set.of());
        repository.save(stored);
        repository.appendHistory(List.of(TaskEvent.created(stored)));
        return new TaskView(stored, false); // tarefa nova não tem dependências
    }

    /** Cadastra a tarefa sem descrição nem prazo. IDs repetidos levantam {@link DuplicateTaskException}. */
    public Task add(Task task) {
        return create(task, null, null).task();
    }

    /** Todas as tarefas, na ordem de cadastro. */
    @Transactional(readOnly = true)
    public List<Task> list() {
        return repository.findAll().stream().map(StoredTask::task).toList();
    }

    /** Todas as tarefas com os dados de rastreio e o bloqueio, na ordem de cadastro. */
    @Transactional(readOnly = true)
    public List<TaskView> listViews() {
        List<StoredTask> all = repository.findAll();
        Set<Integer> completed = new HashSet<>(); // a lista já tem todas: o estado das dependências sai dela
        for (StoredTask s : all) {
            if (s.task().status() == TaskStatus.COMPLETED) {
                completed.add(s.task().id());
            }
        }
        return all.stream().map(s -> view(s, completed)).toList();
    }

    /**
     * Uma página das tarefas que passam no filtro, na ordem de cadastro.
     *
     * @param page número da página, a partir de 0
     * @param size tarefas por página, de 1 a {@link #MAX_PAGE_SIZE}
     * @throws IllegalArgumentException página ou tamanho fora da faixa
     */
    @Transactional(readOnly = true)
    public TaskPage search(TaskFilter filter, int page, int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                    "size deve estar entre 1 e " + MAX_PAGE_SIZE + " (recebido " + size + ")");
        }
        if (page < 0 || page > Integer.MAX_VALUE / MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("page fora da faixa (recebido " + page + ")");
        }
        List<StoredTask> tasks = repository.find(filter, page * size, size);
        Set<Integer> completed = completedAmong(tasks.stream().flatMap(s -> s.dependsOn().stream()).toList());
        return new TaskPage(tasks.stream().map(s -> view(s, completed)).toList(), repository.count(filter));
    }

    /**
     * Histórico da tarefa, do mais antigo ao mais recente. Continua disponível depois da exclusão.
     *
     * @throws TaskNotFoundException a tarefa não existe nem tem histórico
     */
    @Transactional(readOnly = true)
    public List<TaskEvent> history(int id) {
        List<TaskEvent> events = repository.findHistory(id);
        if (events.isEmpty()) {
            require(id); // tarefas anteriores ao histórico existem sem nenhuma entrada
        }
        return events;
    }

    /** @throws TaskNotFoundException se não houver tarefa com esse id */
    @Transactional(readOnly = true)
    public Task get(int id) {
        return require(id).task();
    }

    /** @throws TaskNotFoundException se não houver tarefa com esse id */
    @Transactional(readOnly = true)
    public TaskView view(int id) {
        return view(require(id));
    }

    // ---------- edição e exclusão ----------

    /**
     * Altera título, prioridade, descrição e/ou prazo. Campos nulos em {@code changes} não mudam. O estado não é
     * alterado aqui (use {@link #transition}). Se nada mudar de fato (pedido vazio ou valores iguais aos atuais), nada
     * é gravado e {@code updatedAt} fica como estava.
     *
     * @throws TaskNotFoundException    id inexistente
     * @throws IllegalArgumentException {@code changes} nulo, título inválido ou prioridade fora da escala
     */
    public TaskView update(int id, TaskChanges changes) {
        return update(id, changes, ANY_VERSION);
    }

    /**
     * Como {@link #update(int, TaskChanges)}, só se a tarefa atual passar em {@code expected}.
     *
     * @throws TaskChangedException a tarefa não é mais a que o cliente leu
     */
    public TaskView update(int id, TaskChanges changes, Predicate<TaskView> expected) {
        if (changes == null) {
            throw new IllegalArgumentException("as alterações não podem ser nulas");
        }
        StoredTask current = requireVersion(id, expected);
        StoredTask changed = changes.applyTo(current);
        if (changed.equals(current)) {
            return view(current);
        }
        StoredTask updated = changed.withUpdatedAt(nowFor(current));
        save(current, updated);
        return view(updated);
    }

    /**
     * Exclui a tarefa. Se outras dependem dela, a exclusão é recusada: remova essas dependências antes.
     *
     * @throws TaskNotFoundException      id inexistente
     * @throws TaskHasDependentsException há tarefas que dependem desta
     */
    public void delete(int id) {
        delete(id, ANY_VERSION);
    }

    /** Como {@link #delete(int)}, só se a tarefa atual passar em {@code expected}. */
    public void delete(int id, Predicate<TaskView> expected) {
        repository.lockDependencyGraph(); // ninguém passa a depender desta tarefa entre a checagem e a exclusão
        StoredTask current = requireVersion(id, expected);
        List<Integer> dependents = repository.findDependentIds(id);
        if (!dependents.isEmpty()) {
            throw new TaskHasDependentsException(id, dependents);
        }
        repository.deleteById(id);
        repository.appendHistory(List.of(TaskEvent.deleted(id, nowFor(current))));
    }

    // ---------- estados ----------

    /**
     * Muda o estado respeitando o ciclo de vida e as dependências. {@code completedAt} acompanha: preenchido ao
     * concluir e limpo ao reabrir.
     *
     * @throws TaskNotFoundException          id inexistente
     * @throws InvalidTaskTransitionException transição proibida, tarefa com dependências pendentes ou reabertura com
     *                                        dependentes concluídas
     */
    public TaskView transition(int id, TaskStatus target) {
        return transition(id, target, ANY_VERSION);
    }

    /** Como {@link #transition(int, TaskStatus)}, só se a tarefa atual passar em {@code expected}. */
    public TaskView transition(int id, TaskStatus target, Predicate<TaskView> expected) {
        repository.lockDependencyGraph(); // concluir e reabrir dependem do estado de outras tarefas
        StoredTask current = requireVersion(id, expected);
        TaskStatus from = current.task().status();
        from.requireTransitionTo(target, hasPendingDependencies(current, completedAmong(current.dependsOn())));
        if (from == TaskStatus.COMPLETED) {
            List<Integer> dependents = repository.findDependentIds(id);
            Set<Integer> completed = repository.findCompletedIds(dependents);
            List<Integer> completedDependents = dependents.stream().filter(completed::contains).toList();
            if (!completedDependents.isEmpty()) {
                throw InvalidTaskTransitionException.completedDependents(from, target, completedDependents);
            }
        }
        StoredTask updated = current.withStatus(target, nowFor(current));
        save(current, updated);
        return view(updated);
    }

    /** Como {@link #transition}, devolvendo só a tarefa. */
    public Task changeStatus(int id, TaskStatus target) {
        return transition(id, target).task();
    }

    // ---------- filas ----------

    /**
     * IDs das tarefas pendentes por prioridade decrescente (empates na ordem de cadastro). Não aparecem
     * concluídas, canceladas nem bloqueadas por dependências.
     */
    public List<Integer> pendingIds() {
        return pendingIds(BasicPriorityStrategy.INSTANCE, null);
    }

    /**
     * Fila de trabalho ordenada pela estratégia: tarefas abertas e sem bloqueio.
     *
     * @param now instante de referência; {@code null} usa o relógio do serviço
     */
    @Transactional(readOnly = true)
    public List<Integer> pendingIds(PrioritizationStrategy strategy, Instant now) {
        List<RankableTask> snapshot = eligibleSnapshot();
        return ids(strategy.rank(snapshot, nowOrClock(now)));
    }

    /**
     * Tarefas da fila de trabalho (abertas e sem bloqueio) com prazo em até {@code window} a partir de
     * {@code now}, incluindo as já atrasadas. Ordem: prioridade, prazo, criação e id.
     *
     * @param now    {@code null} usa o relógio do serviço
     * @param window {@code null} usa {@link Urgency#DEFAULT_WINDOW}
     */
    @Transactional(readOnly = true)
    public List<Integer> urgentIds(Instant now, Duration window) {
        Instant at = nowOrClock(now);
        Duration w = window != null ? window : Urgency.DEFAULT_WINDOW;
        List<RankableTask> urgent = eligibleSnapshot().stream().filter(t -> Urgency.isUrgent(t, at, w)).toList();
        return ids(new ContextualPriorityStrategy(w).rank(urgent, at));
    }

    /**
     * Tarefas abertas com prazo já vencido, bloqueadas ou não, do prazo mais antigo para o mais recente.
     *
     * @param now {@code null} usa o relógio do serviço
     */
    @Transactional(readOnly = true)
    public List<Integer> overdueIds(Instant now) {
        Instant at = nowOrClock(now);
        List<RankableTask> overdue = allOpenSnapshot().stream().filter(t -> Urgency.isOverdue(t, at)).toList();
        return ids(DeadlinePriorityStrategy.INSTANCE.rank(overdue, at));
    }

    private Instant nowOrClock(Instant now) {
        return now != null ? now : clock.instant();
    }

    private static List<Integer> ids(List<RankableTask> ranked) {
        return ranked.stream().map(r -> Integer.parseInt(r.id())).toList();
    }

    /** Fila de trabalho: abertas e não bloqueadas. */
    private List<RankableTask> eligibleSnapshot() {
        List<StoredTask> open = repository.findOpen();
        Set<Integer> completed = completedAmong(open.stream().flatMap(s -> s.dependsOn().stream()).toList());
        return open.stream()
                .filter(s -> !isBlocked(s, completed))
                .map(TaskService::rankable)
                .toList();
    }

    /** Abertas, inclusive as bloqueadas: atrasada é atrasada mesmo bloqueada. */
    private List<RankableTask> allOpenSnapshot() {
        return repository.findOpen().stream()
                .map(TaskService::rankable)
                .toList();
    }

    /** {@code blocked} fica falso de propósito: o bloqueio já foi decidido por quem monta o snapshot. */
    private static RankableTask rankable(StoredTask s) {
        return new RankableTask(String.valueOf(s.task().id()), s.task().priority(), s.task().status(), s.createdAt(),
                s.dueAt(), false);
    }

    // ---------- dependências ----------

    /** Dependências da tarefa e se ela está bloqueada. */
    @Transactional(readOnly = true)
    public DependencyInfo dependencyInfo(int id) {
        return info(require(id));
    }

    /**
     * Declara que {@code id} depende de {@code dependsOn}.
     *
     * @throws TaskNotFoundException                                         {@code id} inexistente
     * @throws InvalidDependencyException                                   autodependência, duplicata ou
     *                                                                       {@code dependsOn} inexistente (422);
     *                                                                       tarefa concluída ou cancelada (409)
     * @throws com.taskmind.api.domain.exception.CircularDependencyException a nova dependência fecharia um ciclo
     */
    public DependencyInfo addDependency(int id, int dependsOn) {
        repository.lockDependencyGraph(); // duas arestas simultâneas não podem fechar um ciclo juntas
        StoredTask current = require(id);
        // basta o fechamento a partir das duas pontas: um ciclo novo passaria por elas
        DependencyGraph.of(repository.findDependencyClosure(List.of(id, dependsOn)))
                .validateNewDependency(id, dependsOn);
        if (current.task().status().isClosed()) {
            throw InvalidDependencyException.closedTask(id, dependsOn, current.task().status());
        }
        Set<Integer> deps = new LinkedHashSet<>(current.dependsOn());
        deps.add(dependsOn);
        StoredTask updated = current.withDependsOn(deps).withUpdatedAt(nowFor(current));
        save(current, updated);
        return info(updated);
    }

    /**
     * Remove a dependência.
     *
     * @throws TaskNotFoundException       {@code id} inexistente
     * @throws DependencyNotFoundException a tarefa não depende de {@code dependsOn}
     */
    public DependencyInfo removeDependency(int id, int dependsOn) {
        StoredTask current = require(id);
        if (!current.dependsOn().contains(dependsOn)) {
            throw new DependencyNotFoundException(id, dependsOn);
        }
        Set<Integer> deps = new LinkedHashSet<>(current.dependsOn());
        deps.remove(dependsOn);
        StoredTask updated = current.withDependsOn(deps).withUpdatedAt(nowFor(current));
        save(current, updated);
        return info(updated);
    }

    // ---------- auxiliares ----------

    private StoredTask require(int id) {
        return repository.findById(id).orElseThrow(() -> new TaskNotFoundException(id));
    }

    private StoredTask requireVersion(int id, Predicate<TaskView> expected) {
        StoredTask current = require(id);
        if (expected != ANY_VERSION && !expected.test(view(current))) {
            throw new TaskChangedException(id);
        }
        return current;
    }

    /** Grava a mudança e o histórico dela na mesma transação. */
    private void save(StoredTask before, StoredTask after) {
        repository.save(after);
        repository.appendHistory(TaskEvent.between(before, after));
    }

    /**
     * Instante da alteração, nunca anterior à última: o relógio pode recuar (ajuste de NTP, outra instância
     * atrasada), e isso não pode fazer uma edição válida ser recusada.
     */
    private Instant nowFor(StoredTask current) {
        Instant now = clock.instant();
        return now.isBefore(current.updatedAt()) ? current.updatedAt() : now;
    }

    /** Quais de {@code ids} estão concluídas (uma consulta, sem varrer o repositório). */
    private Set<Integer> completedAmong(Collection<Integer> ids) {
        return repository.findCompletedIds(Set.copyOf(ids));
    }

    private static boolean hasPendingDependencies(StoredTask s, Set<Integer> completed) {
        for (int dep : s.dependsOn()) {
            if (!completed.contains(dep)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Regra única de bloqueio: aberta e com alguma dependência não concluída (via {@link TaskStatus#effective}).
     * Usada pela visão da tarefa e pela fila; {@link DependencyInfo#of} aplica a mesma função.
     */
    private static boolean isBlocked(StoredTask s, Set<Integer> completed) {
        return TaskStatus.effective(s.task().status(), hasPendingDependencies(s, completed)) == TaskStatus.BLOCKED;
    }

    private static TaskView view(StoredTask s, Set<Integer> completed) {
        return new TaskView(s, isBlocked(s, completed));
    }

    private TaskView view(StoredTask s) {
        return view(s, completedAmong(s.dependsOn()));
    }

    private DependencyInfo info(StoredTask s) {
        return DependencyInfo.of(s.task().id(), s.task().status(), s.dependsOn(), completedAmong(s.dependsOn()));
    }
}
