package com.taskmind.api.service;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.DomainException;
import com.taskmind.api.domain.exception.DomainException.Kind;
import com.taskmind.api.domain.exception.InvalidDependencyException;
import com.taskmind.api.domain.exception.RuleViolationException;
import com.taskmind.api.domain.prioritization.PrioritizationStrategy;
import com.taskmind.api.persistence.TaskIdentities;
import com.taskmind.api.persistence.TaskIdentities.HistoryEntry;
import com.taskmind.api.persistence.TaskIdentities.Identity;
import com.taskmind.api.repository.TaskFilter;
import com.taskmind.api.security.CurrentUser;
import com.taskmind.api.tenancy.OrganizationService;
import com.taskmind.api.tenancy.Permission;
import com.taskmind.api.tenancy.TenantContext;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Casos de uso de tarefas do {@code /api/v1}: os mesmos do {@link TaskService}, dentro de uma organização.
 *
 * <p>Cada operação, nesta ordem: confere a permissão do usuário na organização ({@link OrganizationService}); abre o
 * escopo da organização ({@link TenantContext}), com o usuário como autor do histórico; traduz os UUIDs públicos
 * para os ids internos e chama o {@link TaskService}; e traduz de volta o resultado e os erros. O id interno nunca sai
 * daqui: os detalhes de erro ({@code taskId}, {@code cycle}...) e as mensagens trazem os UUIDs.
 */
@Service
@Transactional
public class OrganizationTaskService {

    /** Uma tarefa com a identidade pública. */
    public record OrgTask(UUID id, String externalId, TaskView view, List<UUID> dependsOn) {
        public OrgTask {
            dependsOn = List.copyOf(dependsOn);
        }
    }

    /** Dependências com os ids públicos. */
    public record OrgDependencies(UUID id, List<UUID> dependsOn, List<UUID> pending, boolean blocked) {
        public OrgDependencies {
            dependsOn = List.copyOf(dependsOn);
            pending = List.copyOf(pending);
        }
    }

    /** Uma página. */
    public record Page<T>(List<T> items, long total) {
        public Page {
            items = List.copyOf(items);
        }
    }

    /** Detalhes de erro que trazem ids de tarefa. */
    private static final List<String> ID_DETAILS = List.of("taskId", "dependencyId", "cycle", "dependents");

    private final TaskService tasks;
    private final TaskIdentities identities;
    private final OrganizationService organizations;
    private final long maxTasksPerOrganization;

    public OrganizationTaskService(TaskService tasks, TaskIdentities identities, OrganizationService organizations,
            @Value("${taskmind.quotas.tasks-per-organization:100000}") long maxTasksPerOrganization) {
        this.tasks = tasks;
        this.identities = identities;
        this.organizations = organizations;
        this.maxTasksPerOrganization = maxTasksPerOrganization;
    }

    // ---------- cadastro e consulta ----------

    /**
     * Cria a tarefa com id gerado pelo servidor.
     *
     * @throws RuleViolationException 409 {@code DUPLICATE_EXTERNAL_ID} ou {@code QUOTA_EXCEEDED}
     */
    public OrgTask create(CurrentUser user, UUID org, String externalId, String title, int priority,
            String description, Instant dueAt) {
        return in(user, org, Permission.TASK_WRITE, () -> {
            if (identities.countTasks() >= maxTasksPerOrganization) {
                throw new RuleViolationException("QUOTA_EXCEEDED", Kind.CONFLICT, "QuotaExceeded",
                        "limite de tarefas por organização atingido (" + maxTasksPerOrganization + ")",
                        Map.of("limit", maxTasksPerOrganization));
            }
            if (externalId != null && identities.byExternalId(externalId).isPresent()) {
                throw new RuleViolationException("DUPLICATE_EXTERNAL_ID", Kind.CONFLICT, "DuplicateExternalId",
                        "já existe uma tarefa com o externalId '" + externalId + "' nesta organização",
                        Map.of("externalId", externalId));
            }
            int id = identities.allocate();
            TaskView view = tasks.create(new Task(id, title, priority, false), description, dueAt);
            if (externalId != null) {
                identities.setExternalId(id, externalId);
            }
            return describe(List.of(view)).get(0);
        });
    }

    @Transactional(readOnly = true)
    public OrgTask get(CurrentUser user, UUID org, UUID taskId) {
        return in(user, org, Permission.TASK_READ, () -> describe(List.of(tasks.view(internal(taskId)))).get(0));
    }

    /** A tarefa existente com esse {@code externalId}, se houver. */
    @Transactional(readOnly = true)
    public Optional<OrgTask> findByExternalId(CurrentUser user, UUID org, String externalId) {
        return in(user, org, Permission.TASK_READ, () -> {
            OptionalInt id = identities.byExternalId(externalId);
            return id.isEmpty() ? Optional.empty() : Optional.of(describe(List.of(tasks.view(id.getAsInt()))).get(0));
        });
    }

    /** Uma página das tarefas que passam no filtro, na ordem de cadastro. */
    @Transactional(readOnly = true)
    public Page<OrgTask> search(CurrentUser user, UUID org, TaskFilter filter, int page, int size) {
        return in(user, org, Permission.TASK_READ, () -> {
            TaskPage result = tasks.search(filter, page, size);
            return new Page<>(describe(result.tasks()), result.total());
        });
    }

    /** Histórico com autor; continua disponível depois da exclusão. */
    @Transactional(readOnly = true)
    public List<HistoryEntry> history(CurrentUser user, UUID org, UUID taskId) {
        return in(user, org, Permission.TASK_READ, () -> identities.history(internal(taskId)));
    }

    // ---------- edição, exclusão e estados ----------

    public OrgTask update(CurrentUser user, UUID org, UUID taskId, TaskChanges changes,
            Predicate<TaskView> expected) {
        return in(user, org, Permission.TASK_WRITE,
                () -> describe(List.of(tasks.update(internal(taskId), changes, expected))).get(0));
    }

    public void delete(CurrentUser user, UUID org, UUID taskId, Predicate<TaskView> expected) {
        in(user, org, Permission.TASK_DELETE, () -> {
            tasks.delete(internal(taskId), expected);
            return null;
        });
    }

    public OrgTask transition(CurrentUser user, UUID org, UUID taskId, TaskStatus target,
            Predicate<TaskView> expected) {
        return in(user, org, Permission.TASK_STATUS,
                () -> describe(List.of(tasks.transition(internal(taskId), target, expected))).get(0));
    }

    // ---------- filas ----------

    @Transactional(readOnly = true)
    public List<UUID> pending(CurrentUser user, UUID org, PrioritizationStrategy strategy, Instant now) {
        return in(user, org, Permission.TASK_READ, () -> publicIds(tasks.pendingIds(strategy, now)));
    }

    @Transactional(readOnly = true)
    public List<UUID> urgent(CurrentUser user, UUID org, Instant now, Duration window) {
        return in(user, org, Permission.TASK_READ, () -> publicIds(tasks.urgentIds(now, window)));
    }

    @Transactional(readOnly = true)
    public List<UUID> overdue(CurrentUser user, UUID org, Instant now) {
        return in(user, org, Permission.TASK_READ, () -> publicIds(tasks.overdueIds(now)));
    }

    // ---------- dependências ----------

    @Transactional(readOnly = true)
    public OrgDependencies dependencies(CurrentUser user, UUID org, UUID taskId) {
        return in(user, org, Permission.TASK_READ, () -> dependencies(tasks.dependencyInfo(internal(taskId))));
    }

    public OrgDependencies addDependency(CurrentUser user, UUID org, UUID taskId, UUID dependsOn) {
        return in(user, org, Permission.TASK_WRITE, () -> {
            int id = internal(taskId);
            int dependency = identities.internalId(dependsOn)
                    .orElseThrow(() -> InvalidDependencyException.unknownDependency(taskId, dependsOn));
            return dependencies(tasks.addDependency(id, dependency));
        });
    }

    public OrgDependencies removeDependency(CurrentUser user, UUID org, UUID taskId, UUID dependsOn) {
        return in(user, org, Permission.TASK_WRITE, () -> {
            int id = internal(taskId);
            int dependency = identities.internalId(dependsOn).orElseThrow(() -> new RuleViolationException(
                    "DEPENDENCY_NOT_FOUND", Kind.NOT_FOUND, "DependencyNotFoundException",
                    "a tarefa " + taskId + " não depende da tarefa " + dependsOn,
                    orderedMap("taskId", taskId, "dependencyId", dependsOn)));
            return dependencies(tasks.removeDependency(id, dependency));
        });
    }

    // ---------- auxiliares ----------

    /** Confere a permissão, abre o escopo da organização e traduz os erros de tarefa para os ids públicos. */
    private <T> T in(CurrentUser user, UUID org, Permission permission, Supplier<T> work) {
        organizations.authorize(user, org, permission);
        try (TenantContext.Scope scope = TenantContext.open(org, user.subject())) {
            try {
                return work.get();
            } catch (RuleViolationException e) {
                throw e;
            } catch (DomainException e) {
                throw translate(e); // ainda no escopo: a tradução consulta as identidades da organização
            }
        }
    }

    private int internal(UUID taskId) {
        return identities.internalId(taskId).orElseThrow(() -> new RuleViolationException("TASK_NOT_FOUND",
                Kind.NOT_FOUND, "TaskNotFoundException", "tarefa " + taskId + " não encontrada",
                Map.of("taskId", taskId)));
    }

    private List<OrgTask> describe(List<TaskView> views) {
        Map<Integer, Identity> ids = identities.describe(views.stream()
                .flatMap(v -> Stream.concat(Stream.of(v.task().id()), v.stored().dependsOn().stream()))
                .toList());
        List<OrgTask> result = new ArrayList<>(views.size());
        for (TaskView v : views) {
            Identity identity = ids.get(v.task().id());
            result.add(new OrgTask(identity.publicId(), identity.externalId(), v,
                    v.stored().dependsOn().stream().map(d -> ids.get(d).publicId()).toList()));
        }
        return result;
    }

    private OrgDependencies dependencies(DependencyInfo info) {
        Map<Integer, Identity> ids = identities.describe(
                Stream.concat(Stream.of(info.id()), info.dependsOn().stream()).toList());
        return new OrgDependencies(ids.get(info.id()).publicId(), toPublic(info.dependsOn(), ids),
                toPublic(info.pending(), ids), info.blocked());
    }

    private List<UUID> publicIds(List<Integer> internalIds) {
        return toPublic(internalIds, identities.describe(internalIds));
    }

    private static List<UUID> toPublic(Collection<Integer> internalIds, Map<Integer, Identity> ids) {
        return internalIds.stream().map(i -> ids.get(i).publicId()).toList();
    }

    /**
     * A mesma regra violada, com os ids internos trocados pelos públicos nos detalhes e na mensagem. Ids que não são
     * da organização (não deveriam aparecer) saem da lista em vez de vazar.
     */
    private RuleViolationException translate(DomainException e) {
        List<Integer> internalIds = new ArrayList<>();
        for (String key : ID_DETAILS) {
            Object value = e.details().get(key);
            Stream<?> values = value instanceof Collection<?> c ? c.stream() : Stream.ofNullable(value);
            values.map(OrganizationTaskService::asId).flatMap(Optional::stream).forEach(internalIds::add);
        }
        Map<Integer, Identity> ids = identities.describe(internalIds);
        Map<String, Object> details = new LinkedHashMap<>();
        e.details().forEach((key, value) -> details.put(key, ID_DETAILS.contains(key) ? toPublic(value, ids) : value));
        return new RuleViolationException(e.code(), e.kind(), e.errorName(), replaceIds(e.getMessage(), ids),
                details);
    }

    /**
     * Troca cada id interno (inteiro, ou texto só com dígitos, como no ciclo) pelo UUID. Um id sem identidade na
     * organização não deveria aparecer; se aparecer, sai da lista (ou vira "?") em vez de vazar.
     */
    private static Object toPublic(Object value, Map<Integer, Identity> ids) {
        if (value instanceof Collection<?> c) {
            return c.stream().map(x -> toPublic(x, ids)).filter(x -> !"?".equals(x)).toList();
        }
        Optional<Integer> id = asId(value);
        if (id.isEmpty()) {
            return value;
        }
        Identity identity = ids.get(id.get());
        return identity != null ? identity.publicId() : "?";
    }

    /** O id interno que {@code value} representa: um inteiro ou um texto só de dígitos. */
    private static Optional<Integer> asId(Object value) {
        if (value instanceof Integer i) {
            return Optional.of(i);
        }
        return value instanceof String text && text.matches("\\d{1,10}") ? parse(text) : Optional.empty();
    }

    /** Números da mensagem que são ids internos conhecidos viram UUIDs; os demais números ficam. */
    private static String replaceIds(String message, Map<Integer, Identity> ids) {
        if (message == null || ids.isEmpty()) {
            return message;
        }
        Matcher m = Pattern.compile("\\b\\d+\\b").matcher(message);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Identity identity = parse(m.group()).map(ids::get).orElse(null);
            m.appendReplacement(out, Matcher.quoteReplacement(identity != null
                    ? identity.publicId().toString() : m.group()));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static Optional<Integer> parse(String digits) {
        try {
            return Optional.of(Integer.valueOf(digits));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static Map<String, Object> orderedMap(String k1, Object v1, String k2, Object v2) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(k1, v1);
        map.put(k2, v2);
        return map;
    }
}
