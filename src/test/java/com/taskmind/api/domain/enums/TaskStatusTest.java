package com.taskmind.api.domain.enums;

import static com.taskmind.api.domain.enums.TaskStatus.BLOCKED;
import static com.taskmind.api.domain.enums.TaskStatus.CANCELLED;
import static com.taskmind.api.domain.enums.TaskStatus.COMPLETED;
import static com.taskmind.api.domain.enums.TaskStatus.IN_PROGRESS;
import static com.taskmind.api.domain.enums.TaskStatus.PENDING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.exception.InvalidTaskTransitionException;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TaskStatusTest {

    /** Tabela completa e explícita: qualquer par fora dela tem de ser rejeitado. */
    private static boolean allowed(TaskStatus from, TaskStatus to) {
        return switch (from) {
            case PENDING -> Set.of(IN_PROGRESS, COMPLETED, CANCELLED).contains(to);
            case IN_PROGRESS -> Set.of(PENDING, COMPLETED, CANCELLED).contains(to);
            case COMPLETED -> to == PENDING;
            case CANCELLED, BLOCKED -> false;
        };
    }

    @Test
    void tabelaDeTransicoesCobreTodosOsParesDeEstados() {
        for (TaskStatus from : TaskStatus.values()) {
            for (TaskStatus to : TaskStatus.values()) {
                assertEquals(allowed(from, to), from.canTransitionTo(to), from + " -> " + to);
            }
        }
    }

    @Test
    void mudarParaOMesmoEstadoNaoEPermitido() {
        for (TaskStatus s : TaskStatus.values()) {
            assertFalse(s.canTransitionTo(s), s.toString());
        }
    }

    @Test
    void destinoNuloNaoEPermitido() {
        assertFalse(PENDING.canTransitionTo(null));
        assertThrows(IllegalArgumentException.class, () -> PENDING.requireTransitionTo(null, false));
    }

    @Test
    void canceladaEEstadoFinal() {
        for (TaskStatus to : EnumSet.allOf(TaskStatus.class)) {
            assertFalse(CANCELLED.canTransitionTo(to), to.toString());
        }
    }

    @Test
    void concluidaNaoVoltaAEmAndamentoSemReabrir() {
        InvalidTaskTransitionException e =
                assertThrows(InvalidTaskTransitionException.class,
                        () -> COMPLETED.requireTransitionTo(IN_PROGRESS, false));
        assertEquals(COMPLETED, e.from());
        assertEquals(IN_PROGRESS, e.to());
        COMPLETED.requireTransitionTo(PENDING, false); // reabertura
    }

    @Test
    void blockedNuncaPodeSerDefinidoDiretamente() {
        for (TaskStatus from : TaskStatus.values()) {
            InvalidTaskTransitionException e = assertThrows(InvalidTaskTransitionException.class,
                    () -> from.requireTransitionTo(BLOCKED, false));
            // motivo explícito, não "transição inválida" genérica
            assertTrue(e.getMessage().contains("derivado"), e.getMessage());
            assertThrows(InvalidTaskTransitionException.class, () -> from.requireTransitionTo(BLOCKED, true));
        }
    }

    @Test
    void tarefaComDependenciasPendentesNaoIniciaNemConclui() {
        InvalidTaskTransitionException e =
                assertThrows(InvalidTaskTransitionException.class,
                        () -> PENDING.requireTransitionTo(IN_PROGRESS, true));
        assertTrue(e.getMessage().contains("dependências pendentes"), e.getMessage());
        assertThrows(InvalidTaskTransitionException.class, () -> PENDING.requireTransitionTo(COMPLETED, true));
        assertThrows(InvalidTaskTransitionException.class, () -> IN_PROGRESS.requireTransitionTo(COMPLETED, true));
    }

    @Test
    void tarefaComDependenciasPendentesPodeSerCanceladaOuReaberta() {
        PENDING.requireTransitionTo(CANCELLED, true);
        IN_PROGRESS.requireTransitionTo(PENDING, true);
        COMPLETED.requireTransitionTo(PENDING, true);
    }

    @Test
    void semDependenciasPendentesAsTransicoesPermitidasPassam() {
        PENDING.requireTransitionTo(IN_PROGRESS, false);
        PENDING.requireTransitionTo(COMPLETED, false);
        IN_PROGRESS.requireTransitionTo(COMPLETED, false);
    }

    @Test
    void codigoDeErroEEstavelParaOContratoHttp() {
        assertEquals("INVALID_TASK_TRANSITION", InvalidTaskTransitionException.CODE);
    }

    @Test
    void estadoEfetivoDerivaBlockedSoParaTarefasAbertas() {
        assertEquals(BLOCKED, TaskStatus.effective(PENDING, true));
        assertEquals(BLOCKED, TaskStatus.effective(IN_PROGRESS, true));
        assertEquals(PENDING, TaskStatus.effective(PENDING, false));
        assertEquals(COMPLETED, TaskStatus.effective(COMPLETED, true));
        assertEquals(CANCELLED, TaskStatus.effective(CANCELLED, true));
    }

    @Test
    void estadoEfetivoRejeitaBlockedGravadoENulo() {
        assertThrows(IllegalArgumentException.class, () -> TaskStatus.effective(BLOCKED, false));
        assertThrows(IllegalArgumentException.class, () -> TaskStatus.effective(null, false));
    }

    @Test
    void soBlockedNaoEPersistivel() {
        for (TaskStatus s : TaskStatus.values()) {
            assertEquals(s != BLOCKED, s.isPersistable(), s.toString());
        }
    }

    @Test
    void allowedTransitionsConcordaComCanTransitionToEEImutavel() {
        for (TaskStatus from : TaskStatus.values()) {
            for (TaskStatus to : TaskStatus.values()) {
                assertEquals(from.allowedTransitions().contains(to), from.canTransitionTo(to), from + " -> " + to);
            }
            assertThrows(UnsupportedOperationException.class, () -> from.allowedTransitions().add(TaskStatus.PENDING));
        }
    }

    @Test
    void mensagemDeTransicaoNegadaDizOQueEPossivel() {
        InvalidTaskTransitionException mesmo = assertThrows(InvalidTaskTransitionException.class,
                () -> TaskStatus.PENDING.requireTransitionTo(TaskStatus.PENDING, false));
        assertTrue(mesmo.getMessage().contains("já está em PENDING"), mesmo.getMessage());

        InvalidTaskTransitionException fim = assertThrows(InvalidTaskTransitionException.class,
                () -> TaskStatus.CANCELLED.requireTransitionTo(TaskStatus.PENDING, false));
        assertTrue(fim.getMessage().contains("estado final"), fim.getMessage());

        InvalidTaskTransitionException opcoes = assertThrows(InvalidTaskTransitionException.class,
                () -> TaskStatus.COMPLETED.requireTransitionTo(TaskStatus.IN_PROGRESS, false));
        assertTrue(opcoes.getMessage().contains("[PENDING]"), opcoes.getMessage());
    }

    @Test
    void cadaRecusaTemOMotivoCertoEAllowedSoQuandoVemDaTabela() {
        assertRecusa(PENDING, BLOCKED, false, InvalidTaskTransitionException.Reason.DERIVED_STATUS, null);
        assertRecusa(PENDING, PENDING, false, InvalidTaskTransitionException.Reason.SAME_STATUS,
                List.of(IN_PROGRESS, COMPLETED, CANCELLED));
        assertRecusa(CANCELLED, PENDING, false, InvalidTaskTransitionException.Reason.FINAL_STATUS, List.of());
        assertRecusa(COMPLETED, IN_PROGRESS, false, InvalidTaskTransitionException.Reason.NOT_ALLOWED,
                List.of(PENDING));
        assertRecusa(PENDING, IN_PROGRESS, true, InvalidTaskTransitionException.Reason.PENDING_DEPENDENCIES, null);
    }

    private static void assertRecusa(TaskStatus from, TaskStatus to, boolean pending,
                                     InvalidTaskTransitionException.Reason reason, List<TaskStatus> allowed) {
        InvalidTaskTransitionException e = assertThrows(InvalidTaskTransitionException.class,
                () -> from.requireTransitionTo(to, pending));
        assertEquals(reason, e.reason(), from + " -> " + to);
        assertEquals(allowed, e.details().get("allowed"), from + " -> " + to);
    }
}
