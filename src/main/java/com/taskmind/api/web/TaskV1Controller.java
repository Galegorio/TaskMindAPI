package com.taskmind.api.web;

import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.prioritization.Urgency;
import com.taskmind.api.repository.TaskFilter;
import com.taskmind.api.security.CurrentUser;
import com.taskmind.api.service.OrganizationTaskService;
import com.taskmind.api.service.OrganizationTaskService.OrgTask;
import com.taskmind.api.web.V1Dto.CreateTaskRequest;
import com.taskmind.api.web.V1Dto.DependenciesResponse;
import com.taskmind.api.web.V1Dto.DependencyV1Request;
import com.taskmind.api.web.V1Dto.HistoryResponse;
import com.taskmind.api.web.V1Dto.PageResponse;
import com.taskmind.api.web.V1Dto.Paging;
import com.taskmind.api.web.V1Dto.TaskV1Response;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/v1}: tarefas de uma organização. Mesmas regras das rotas antigas, com estas diferenças de contrato:
 *
 * <ul>
 *   <li>a tarefa é identificada por UUID gerado pelo servidor; o id do cliente vai em {@code externalId};
 *   <li>listagens e filas sempre paginadas (padrão 50, máximo 200), num envelope com o total;
 *   <li>alterar, excluir e mudar o estado exigem {@code If-Match} com o ETag do GET: sem ele, 428; versão velha, 412;
 *   <li>o histórico traz quem fez cada mudança ({@code actor}).
 * </ul>
 *
 * <p>Permissões: ler, todos os papéis; mudar o estado, a partir de COURIER; criar e editar, a partir de MEMBER;
 * excluir, a partir de MANAGER.
 */
@Tag(name = "v1 - Tarefas", description = "Tarefas de uma organização")
@SecurityRequirement(name = "bearer")
@RestController
@RequestMapping("/api/v1/organizations/{org}")
@Validated
public class TaskV1Controller {

    private final OrganizationTaskService tasks;

    public TaskV1Controller(OrganizationTaskService tasks) {
        this.tasks = tasks;
    }

    @PostMapping("/tasks")
    public ResponseEntity<TaskV1Response> create(CurrentUser user, @PathVariable("org") UUID org,
            @Valid @RequestBody CreateTaskRequest request) {
        OrgTask task = tasks.create(user, org, request.externalId(), request.title(), request.priority(),
                request.description(), request.dueAt());
        return withEtag(ResponseEntity.status(HttpStatus.CREATED), task);
    }

    /**
     * Uma página das tarefas, na ordem de cadastro, com filtros opcionais. Com {@code externalId}, a página traz só a
     * tarefa com esse id do cliente (ou nenhuma).
     */
    @GetMapping("/tasks")
    public PageResponse<TaskV1Response> list(CurrentUser user, @PathVariable("org") UUID org,
            @RequestParam(name = "status", required = false) TaskStatus status,
            @RequestParam(name = "priority", required = false) Integer priority,
            @RequestParam(name = "dueBefore", required = false) Instant dueBefore,
            @RequestParam(name = "externalId", required = false) @Size(min = 1, max = 100) String externalId,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        if (externalId != null) {
            return paging.slice(tasks.findByExternalId(user, org, externalId).map(TaskV1Response::from).stream()
                    .toList());
        }
        OrganizationTaskService.Page<OrgTask> result = tasks.search(user, org,
                new TaskFilter(status, priority, dueBefore), paging.page(), paging.size());
        return new PageResponse<>(result.items().stream().map(TaskV1Response::from).toList(), paging.page(),
                paging.size(), result.total());
    }

    @GetMapping("/tasks/{task}")
    public ResponseEntity<TaskV1Response> get(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("task") UUID task) {
        return withEtag(ResponseEntity.ok(), tasks.get(user, org, task));
    }

    /** Altera título, prioridade, descrição e/ou prazo (campos ausentes não mudam). Exige {@code If-Match}. */
    @PatchMapping("/tasks/{task}")
    public ResponseEntity<TaskV1Response> update(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("task") UUID task, @Valid @RequestBody UpdateTaskRequest request,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        String condition = V1Dto.requireIfMatch(ifMatch);
        return withEtag(ResponseEntity.ok(),
                tasks.update(user, org, task, request.toChanges(), TaskEtag.matching(condition)));
    }

    /** Exclui a tarefa. Exige {@code If-Match}; se outras dependem dela, 409. */
    @DeleteMapping("/tasks/{task}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(CurrentUser user, @PathVariable("org") UUID org, @PathVariable("task") UUID task,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        tasks.delete(user, org, task, TaskEtag.matching(V1Dto.requireIfMatch(ifMatch)));
    }

    /** Muda o estado. Exige {@code If-Match}; transição inválida ou dependências pendentes, 409. */
    @PatchMapping("/tasks/{task}/status")
    public ResponseEntity<TaskV1Response> changeStatus(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("task") UUID task, @Valid @RequestBody StatusRequest request,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        String condition = V1Dto.requireIfMatch(ifMatch);
        return withEtag(ResponseEntity.ok(),
                tasks.transition(user, org, task, request.status(), TaskEtag.matching(condition)));
    }

    /** Histórico com autor, do mais antigo ao mais recente; continua disponível depois da exclusão. */
    @GetMapping("/tasks/{task}/history")
    public List<HistoryResponse> history(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("task") UUID task) {
        return tasks.history(user, org, task).stream().map(HistoryResponse::from).toList();
    }

    @GetMapping("/tasks/{task}/dependencies")
    public DependenciesResponse dependencies(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("task") UUID task) {
        return DependenciesResponse.from(tasks.dependencies(user, org, task));
    }

    /** A tarefa passa a depender de outra da mesma organização. Ciclo: 409; inexistente ou repetida: 422. */
    @PostMapping("/tasks/{task}/dependencies")
    @ResponseStatus(HttpStatus.CREATED)
    public DependenciesResponse addDependency(CurrentUser user, @PathVariable("org") UUID org,
            @PathVariable("task") UUID task, @Valid @RequestBody DependencyV1Request request) {
        return DependenciesResponse.from(tasks.addDependency(user, org, task, request.dependsOn()));
    }

    @DeleteMapping("/tasks/{task}/dependencies/{dependsOn}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeDependency(CurrentUser user, @PathVariable("org") UUID org, @PathVariable("task") UUID task,
            @PathVariable("dependsOn") UUID dependsOn) {
        tasks.removeDependency(user, org, task, dependsOn);
    }

    /** Fila de trabalho (abertas e sem bloqueio), pela estratégia; paginada. */
    @GetMapping("/queues/pending")
    public PageResponse<UUID> pending(CurrentUser user, @PathVariable("org") UUID org,
            @RequestParam(name = "strategy", required = false) RankStrategy strategy,
            @RequestParam(name = "now", required = false) Instant now,
            @RequestParam(name = "urgentWindowMinutes", required = false) BigDecimal urgentWindowMinutes,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        RankStrategy chosen = strategy != null ? strategy : RankStrategy.BASIC;
        return paging.slice(tasks.pending(user, org, chosen.create(window(urgentWindowMinutes)), now));
    }

    /** Pendentes com prazo dentro da janela de urgência (padrão 30 min), inclusive atrasadas; paginada. */
    @GetMapping("/queues/urgent")
    public PageResponse<UUID> urgent(CurrentUser user, @PathVariable("org") UUID org,
            @RequestParam(name = "now", required = false) Instant now,
            @RequestParam(name = "urgentWindowMinutes", required = false) BigDecimal urgentWindowMinutes,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        return paging.slice(tasks.urgent(user, org, now, window(urgentWindowMinutes)));
    }

    /** Abertas com prazo vencido, do mais antigo ao mais recente; paginada. */
    @GetMapping("/queues/overdue")
    public PageResponse<UUID> overdue(CurrentUser user, @PathVariable("org") UUID org,
            @RequestParam(name = "now", required = false) Instant now,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        Paging paging = Paging.of(page, size);
        return paging.slice(tasks.overdue(user, org, now));
    }

    private static Duration window(BigDecimal minutes) {
        return minutes == null ? Urgency.DEFAULT_WINDOW : Urgency.windowOfMinutes(minutes);
    }

    /** ETag do estado da tarefa: o mesmo valor serve de {@code If-Match} nas alterações. */
    private static ResponseEntity<TaskV1Response> withEtag(ResponseEntity.BodyBuilder builder, OrgTask task) {
        return builder.eTag(TaskEtag.of(TaskResponse.from(task.view())))
                .body(TaskV1Response.from(task));
    }
}
