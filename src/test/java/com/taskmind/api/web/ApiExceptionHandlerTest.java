package com.taskmind.api.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.taskmind.api.domain.enums.TaskStatus;
import com.taskmind.api.domain.exception.CircularDependencyException;
import com.taskmind.api.domain.exception.DependencyNotFoundException;
import com.taskmind.api.domain.exception.DomainException;
import com.taskmind.api.domain.exception.DuplicateTaskException;
import com.taskmind.api.domain.exception.InvalidDependencyException;
import com.taskmind.api.domain.exception.InvalidTaskTransitionException;
import com.taskmind.api.domain.exception.TaskHasDependentsException;
import com.taskmind.api.domain.exception.TaskNotFoundException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private static void check(ResponseEntity<Map<String, Object>> r, int status, String error, String code) {
        assertEquals(status, r.getStatusCode().value());
        assertEquals(error, r.getBody().get("error"));
        assertEquals(code, r.getBody().get("code"));
    }

    @Test
    void naoEncontradoDevolve404ComCodigo() {
        check(handler.domain(new TaskNotFoundException(9)), 404, "TaskNotFoundException", "TASK_NOT_FOUND");
        check(handler.domain(new DependencyNotFoundException(1, 2)), 404, "DependencyNotFoundException",
                "DEPENDENCY_NOT_FOUND");
    }

    @Test
    void transicaoInvalidaDevolve409() {
        check(handler.domain(
                InvalidTaskTransitionException.pendingDependencies(TaskStatus.PENDING, TaskStatus.COMPLETED)),
                409, "InvalidTaskTransitionException", "INVALID_TASK_TRANSITION");
    }

    @Test
    void dependenciaInvalidaDevolve422() {
        check(handler.domain(InvalidDependencyException.selfDependency(1)), 422, "InvalidDependencyException",
                "INVALID_DEPENDENCY");
    }

    @Test
    void cicloDevolve409ComOCaminho() {
        ResponseEntity<Map<String, Object>> r = handler.domain(new CircularDependencyException(List.of("1", "2", "1")));
        check(r, 409, "CircularDependencyException", "CIRCULAR_DEPENDENCY");
        assertEquals(List.of("1", "2", "1"), r.getBody().get("cycle"));
    }

    @Test
    void argumentoIlegalDevolve422ComMensagem() {
        ResponseEntity<Map<String, Object>> r = handler.illegalArgument(new IllegalArgumentException("ruim"));
        assertEquals(422, r.getStatusCode().value());
        assertEquals("ValidationError", r.getBody().get("error"));
        assertEquals(List.of("ruim"), r.getBody().get("messages"));
    }

    @Test
    void exclusaoComDependentesDevolve409ComAsTarefas() {
        ResponseEntity<Map<String, Object>> r = handler.domain(new TaskHasDependentsException(1, List.of(2, 3)));
        check(r, 409, "TaskHasDependentsException", "TASK_HAS_DEPENDENTS");
        assertEquals(List.of(2, 3), r.getBody().get("dependents"));
        assertEquals(1, r.getBody().get("taskId"));
        assertEquals("a tarefa 1 não pode ser excluída: as tarefas [2, 3] dependem dela"
                        + " (remova essas dependências antes)",
                r.getBody().get("message"));
    }

    @Test
    void idDuplicadoDevolve409ComCodigo() {
        ResponseEntity<Map<String, Object>> r = handler.domain(new DuplicateTaskException(101));
        check(r, 409, "DuplicateTaskException", "DUPLICATE_TASK");
        assertEquals("já existe uma tarefa com id 101", r.getBody().get("message"));
        assertEquals(101, r.getBody().get("taskId"));
    }

    @Test
    void todoKindTemStatusHttp() {
        for (DomainException.Kind kind : DomainException.Kind.values()) {
            assertNotNull(ApiExceptionHandler.statusOf(kind), kind.name());
        }
    }

    @Test
    void corpoTemOrdemEstavelComExtrasNoFim() {
        ResponseEntity<Map<String, Object>> r = handler.domain(new TaskHasDependentsException(1, List.of(2)));
        assertEquals(List.of("error", "code", "message", "taskId", "dependents"),
                List.copyOf(r.getBody().keySet()));
    }

    @Test
    void dependenciaInexistenteTrazOsDoisIdsEmCamposProprios() {
        ResponseEntity<Map<String, Object>> r = handler.domain(new DependencyNotFoundException(2, 1));
        check(r, 404, "DependencyNotFoundException", "DEPENDENCY_NOT_FOUND");
        assertEquals("a tarefa 2 não depende da tarefa 1", r.getBody().get("message"));
        assertEquals(List.of("error", "code", "message", "taskId", "dependencyId"), List.copyOf(r.getBody().keySet()));
        assertEquals(2, r.getBody().get("taskId"));
        assertEquals(1, r.getBody().get("dependencyId"));
    }

    @Test
    void transicaoInvalidaTrazOrigemEDestinoEmCamposProprios() {
        ResponseEntity<Map<String, Object>> r = handler.domain(
                InvalidTaskTransitionException.notAllowed(TaskStatus.CANCELLED, TaskStatus.PENDING));
        assertEquals(List.of("error", "code", "message", "from", "to", "reason", "allowed"),
                List.copyOf(r.getBody().keySet()));
        assertEquals(TaskStatus.CANCELLED, r.getBody().get("from"));
        assertEquals(TaskStatus.PENDING, r.getBody().get("to"));
        assertEquals(InvalidTaskTransitionException.Reason.FINAL_STATUS, r.getBody().get("reason"));
        assertEquals(List.of(), r.getBody().get("allowed"));
    }

    @Test
    void tarefaInexistenteTrazOIdEmCampoProprio() {
        ResponseEntity<Map<String, Object>> r = handler.domain(new TaskNotFoundException(9));
        assertEquals(List.of("error", "code", "message", "taskId"), List.copyOf(r.getBody().keySet()));
        assertEquals(9, r.getBody().get("taskId"));
    }

    @Test
    void conflitosDoBancoViram409SemDetalhesInternos() {
        ResponseEntity<Map<String, Object>> otimista = handler.concurrency(
                new org.springframework.orm.ObjectOptimisticLockingFailureException("TaskEntity", 1));
        check(otimista, 409, "ConcurrentModification", ApiExceptionHandler.CONCURRENT_MODIFICATION);
        ResponseEntity<Map<String, Object>> restricao = handler.dataIntegrity(
                new org.springframework.dao.DataIntegrityViolationException("violates constraint tasks_pkey"));
        check(restricao, 409, "DataConflict", ApiExceptionHandler.DATA_CONFLICT);
        assertFalse(restricao.getBody().toString().contains("tasks_pkey"));
    }

    @Test
    void logDeRestricaoVioladaNaoLevaOsValoresGravados() {
        java.sql.SQLException banco = new java.sql.SQLException(
                "new row violates check constraint \"tasks_title_not_blank\" Failing row contains (1, segredo)",
                "23514");
        var ex = new org.springframework.dao.DataIntegrityViolationException("could not execute statement",
                new org.hibernate.exception.ConstraintViolationException("insert", banco, "tasks_title_not_blank"));
        String log = ApiExceptionHandler.violation(ex);
        assertEquals("constraint=tasks_title_not_blank, sqlState=23514", log);
        assertFalse(log.contains("segredo"));
        assertEquals("constraint=null, sqlState=null",
                ApiExceptionHandler.violation(new org.springframework.dao.DataIntegrityViolationException("x")));
    }

    @Test
    void erroInesperadoDevolve500SemVazarDetalhes() {
        ResponseEntity<Map<String, Object>> r = handler.unexpected(new IllegalStateException("senha=segredo"));
        check(r, 500, "InternalError", ApiExceptionHandler.INTERNAL_ERROR);
        assertEquals(List.of("error", "code", "message"), List.copyOf(r.getBody().keySet()));
        assertFalse(r.getBody().toString().contains("segredo"));
    }

    @Test
    void argumentoIlegalTemCodigoDeValidacao() {
        ResponseEntity<Map<String, Object>> r = handler.illegalArgument(new IllegalArgumentException("ruim"));
        assertEquals(ApiExceptionHandler.VALIDATION_FAILED, r.getBody().get("code"));
        assertEquals("ruim", r.getBody().get("message"));
        assertEquals(List.of("error", "code", "message", "messages"), List.copyOf(r.getBody().keySet()));
    }
}
