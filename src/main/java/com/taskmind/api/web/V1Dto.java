package com.taskmind.api.web;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.DomainException.Kind;
import com.taskmind.api.domain.exception.RuleViolationException;
import com.taskmind.api.persistence.TaskIdentities.HistoryEntry;
import com.taskmind.api.repository.TaskEvent;
import com.taskmind.api.service.OrganizationTaskService.OrgDependencies;
import com.taskmind.api.service.OrganizationTaskService.OrgTask;
import com.taskmind.api.service.TaskView;
import com.taskmind.api.tenancy.OrganizationRole;
import com.taskmind.api.tenancy.OrganizationService.Membership;
import com.taskmind.api.tenancy.OrganizationService.Organization;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Corpos de requisição e resposta do {@code /api/v1}. Diferenças em relação às rotas antigas: ids são UUIDs gerados
 * pelo servidor (o cliente pode guardar o seu em {@code externalId}); {@code completed} saiu (use {@code status});
 * listagens vêm sempre paginadas, num envelope.
 */
final class V1Dto {

    /** Tamanho padrão e máximo das páginas do v1. */
    static final int DEFAULT_PAGE_SIZE = 50;
    static final int MAX_PAGE_SIZE = 200;

    private V1Dto() {
    }

    /** Uma página: os itens, a página pedida (a partir de 0), o tamanho e o total somando todas. */
    record PageResponse<T>(List<T> items, int page, int size, long total) {
        PageResponse {
            items = List.copyOf(items);
        }
    }

    /** Página e tamanho validados: página >= 0; tamanho de 1 a {@value #MAX_PAGE_SIZE} (padrão 50). */
    record Paging(int page, int size) {

        static Paging of(Integer page, Integer size) {
            int p = page == null ? 0 : page;
            int s = size == null ? DEFAULT_PAGE_SIZE : size;
            if (s < 1 || s > MAX_PAGE_SIZE) {
                throw new IllegalArgumentException("size deve estar entre 1 e " + MAX_PAGE_SIZE + " (recebido " + s
                        + ")");
            }
            if (p < 0 || p > Integer.MAX_VALUE / MAX_PAGE_SIZE) {
                throw new IllegalArgumentException("page fora da faixa (recebido " + p + ")");
            }
            return new Paging(p, s);
        }

        int offset() {
            return page * size;
        }

        /** Recorta uma lista já completa (filas, que são calculadas inteiras). */
        <T> PageResponse<T> slice(List<T> all) {
            int from = (int) Math.min(all.size(), (long) offset());
            int to = Math.min(all.size(), from + size);
            return new PageResponse<>(all.subList(from, to), page, size, all.size());
        }
    }

    // ---------- organizações ----------

    record CreateOrganizationRequest(
            @NotBlank @Pattern(regexp = "^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$",
                    message = "use de 1 a 63 letras minúsculas, dígitos e hífens, sem hífen nas pontas") String slug,
            @NotBlank @Size(max = 200) String name) {
    }

    record RenameOrganizationRequest(@NotBlank @Size(max = 200) String name) {
    }

    /** @param role papel de quem consulta; {@code null} para administrador da plataforma sem vínculo */
    record OrganizationResponse(UUID id, String slug, String name, Instant createdAt, OrganizationRole role) {
        static OrganizationResponse from(Organization o, OrganizationRole role) {
            return new OrganizationResponse(o.id(), o.slug(), o.name(), o.createdAt(), role);
        }
    }

    record MemberRequest(@NotNull OrganizationRole role) {
    }

    record MemberResponse(String subject, OrganizationRole role, Instant createdAt) {
        static MemberResponse from(Membership m) {
            return new MemberResponse(m.subject(), m.role(), m.createdAt());
        }
    }

    /** Quem está autenticado. */
    record MeResponse(String subject, boolean platformAdmin) {
    }

    // ---------- tarefas ----------

    /** Corpo do POST de tarefa. A tarefa nasce PENDING; o estado muda em {@code /status}. */
    record CreateTaskRequest(
            @Size(min = 1, max = 100) @Pattern(regexp = ".*\\S.*", message = "não pode ser só espaços")
            String externalId,
            @NotBlank @Size(max = Task.MAX_TITLE_LENGTH) String title,
            @NotNull @Min(Task.MIN_PRIORITY) @Max(Task.MAX_PRIORITY) Integer priority,
            @Size(max = Task.MAX_DESCRIPTION_LENGTH) String description,
            Instant dueAt) {
    }

    record TaskV1Response(
            UUID id,
            String externalId,
            String title,
            int priority,
            TaskStatus status,
            boolean blocked,
            String description,
            Instant createdAt,
            Instant updatedAt,
            Instant dueAt,
            Instant completedAt,
            List<UUID> dependsOn) {

        TaskV1Response {
            dependsOn = List.copyOf(dependsOn);
        }

        static TaskV1Response from(OrgTask t) {
            TaskView v = t.view();
            return new TaskV1Response(t.id(), t.externalId(), v.task().title(), v.task().priority(), v.task().status(),
                    v.blocked(), v.description(), v.createdAt(), v.updatedAt(), v.dueAt(), v.completedAt(),
                    t.dependsOn());
        }
    }

    record HistoryResponse(Instant at, TaskEvent.Type type, String field, String oldValue, String newValue,
            String actor) {
        static HistoryResponse from(HistoryEntry h) {
            TaskEvent e = h.event();
            return new HistoryResponse(e.at(), e.type(), e.field(), e.oldValue(), e.newValue(), h.actor());
        }
    }

    record DependencyV1Request(@NotNull UUID dependsOn) {
    }

    record DependenciesResponse(UUID id, List<UUID> dependsOn, List<UUID> pending, boolean blocked) {
        DependenciesResponse {
            dependsOn = List.copyOf(dependsOn);
            pending = List.copyOf(pending);
        }

        static DependenciesResponse from(OrgDependencies d) {
            return new DependenciesResponse(d.id(), d.dependsOn(), d.pending(), d.blocked());
        }
    }

    /**
     * {@code If-Match} obrigatório no v1 (atualização perdida não passa em silêncio): ausente ou {@code *}, 428.
     *
     * @return o próprio valor, validado
     */
    static String requireIfMatch(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank() || "*".equals(ifMatch.trim())) {
            throw new RuleViolationException("PRECONDITION_REQUIRED", Kind.PRECONDITION_REQUIRED,
                    "PreconditionRequired",
                    "envie o cabeçalho If-Match com o ETag da tarefa (obtido no GET); '*' não vale no /api/v1");
        }
        return ifMatch;
    }
}
