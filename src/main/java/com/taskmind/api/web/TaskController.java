package com.taskmind.api.web;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.prioritization.Urgency;
import com.taskmind.api.repository.TaskFilter;
import com.taskmind.api.service.TaskPage;
import com.taskmind.api.service.TaskService;
import com.taskmind.api.service.TaskView;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * Rotas de tarefas: cadastro, consulta, edição, estados, filas e dependências. Só traduz HTTP para o
 * {@link TaskService} e o resultado para os DTOs de resposta; nenhuma regra de negócio mora aqui.
 */
@Tag(name = "Tarefas", description = "Cadastro, estados, filas e dependências")
@RestController
@RequestMapping("/api")
public class TaskController {

    static final String TOTAL_HEADER = "X-Total-Count";
    private static final int DEFAULT_PAGE_SIZE = 50;

    private final TaskService service;

    public TaskController(TaskService service) {
        this.service = service;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @PostMapping("/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public TaskResponse create(@Valid @RequestBody TaskRequest request) {
        Task task = request.toTask();
        return TaskResponse.from(service.create(task, request.description(), request.dueAt()));
    }

    /**
     * Tarefas na ordem de cadastro. Sem parâmetros, devolve todas. Com qualquer um deles, devolve uma página (padrão: a
     * primeira, com 50 tarefas). O total, somando as páginas, vem em {@code X-Total-Count}.
     */
    @GetMapping("/tasks")
    public ResponseEntity<List<TaskResponse>> list(
            @RequestParam(name = "status", required = false) TaskStatus status,
            @RequestParam(name = "priority", required = false) Integer priority,
            @RequestParam(name = "dueBefore", required = false) Instant dueBefore,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size) {
        TaskPage result;
        if (Stream.of(status, priority, dueBefore, page, size).allMatch(Objects::isNull)) {
            List<TaskView> all = service.listViews();
            result = new TaskPage(all, all.size());
        } else {
            result = service.search(new TaskFilter(status, priority, dueBefore), page == null ? 0 : page,
                    size == null ? DEFAULT_PAGE_SIZE : size);
        }
        return ResponseEntity.ok().header(TOTAL_HEADER, String.valueOf(result.total()))
                .body(result.tasks().stream().map(TaskResponse::from).toList());
    }

    /** Histórico da tarefa, do mais antigo ao mais recente. Continua disponível depois da exclusão. */
    @GetMapping("/tasks/{id}/history")
    public List<TaskEventResponse> history(@PathVariable("id") int id) {
        return service.history(id).stream().map(TaskEventResponse::from).toList();
    }

    @GetMapping("/tasks/{id}")
    public TaskResponse get(@PathVariable("id") int id) {
        return TaskResponse.from(service.view(id));
    }

    /** Altera título, prioridade, descrição e/ou prazo. Campos ausentes não mudam. */
    @PatchMapping("/tasks/{id}")
    public TaskResponse update(@PathVariable("id") int id, @Valid @RequestBody UpdateTaskRequest request,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        return TaskResponse.from(service.update(id, request.toChanges(), TaskEtag.matching(ifMatch)));
    }

    /** Exclui a tarefa. Se outras dependem dela: 409. */
    @DeleteMapping("/tasks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable("id") int id,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        service.delete(id, TaskEtag.matching(ifMatch));
    }

    /** Muda o estado. Transição inválida ou dependências pendentes: 409. */
    @PatchMapping("/tasks/{id}/status")
    public TaskResponse changeStatus(@PathVariable("id") int id, @Valid @RequestBody StatusRequest request,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        return TaskResponse.from(service.transition(id, request.status(), TaskEtag.matching(ifMatch)));
    }

    /**
     * IDs das tarefas pendentes (abertas e sem bloqueio). Sem parâmetros, da maior para a menor prioridade, com
     * empates na ordem de cadastro. Opcionais: {@code strategy} (BASIC, DEADLINE ou CONTEXTUAL), {@code now}
     * (ISO-8601, para resultado reproduzível; formato inválido dá 400) e {@code urgentWindowMinutes} (só
     * CONTEXTUAL, padrão 30).
     */
    @GetMapping("/tasks/pending")
    public List<Integer> pending(
            @RequestParam(name = "strategy", required = false) RankStrategy strategy,
            @RequestParam(name = "now", required = false) Instant now,
            @RequestParam(name = "urgentWindowMinutes", required = false) BigDecimal urgentWindowMinutes) {
        RankStrategy chosen = strategy != null ? strategy : RankStrategy.BASIC;
        return service.pendingIds(chosen.create(window(urgentWindowMinutes)), now);
    }

    /**
     * IDs das tarefas pendentes com prazo em até a janela de urgência (padrão 30 min), inclusive as já atrasadas.
     */
    @GetMapping("/tasks/urgent")
    public List<Integer> urgent(
            @RequestParam(name = "now", required = false) Instant now,
            @RequestParam(name = "urgentWindowMinutes", required = false) BigDecimal urgentWindowMinutes) {
        return service.urgentIds(now, window(urgentWindowMinutes));
    }

    /** IDs das tarefas abertas com prazo vencido (bloqueadas ou não), do prazo mais antigo para o mais recente. */
    @GetMapping("/tasks/overdue")
    public List<Integer> overdue(@RequestParam(name = "now", required = false) Instant now) {
        return service.overdueIds(now);
    }

    @GetMapping("/tasks/{id}/dependencies")
    public DependencyResponse dependencies(@PathVariable("id") int id) {
        return DependencyResponse.from(service.dependencyInfo(id));
    }

    /** A tarefa passa a depender de outra. Ciclo: 409; autodependência, duplicata ou inexistente: 422. */
    @PostMapping("/tasks/{id}/dependencies")
    @ResponseStatus(HttpStatus.CREATED)
    public DependencyResponse addDependency(@PathVariable("id") int id,
                                            @Valid @RequestBody DependencyRequest request) {
        return DependencyResponse.from(service.addDependency(id, request.dependsOn()));
    }

    @DeleteMapping("/tasks/{id}/dependencies/{dependencyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeDependency(@PathVariable("id") int id, @PathVariable("dependencyId") int dependencyId) {
        service.removeDependency(id, dependencyId);
    }

    private static Duration window(BigDecimal minutes) {
        return minutes == null ? Urgency.DEFAULT_WINDOW : Urgency.windowOfMinutes(minutes);
    }
}
