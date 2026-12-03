package com.taskmind.api.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.enums.TaskStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DependencyInfoTest {

    @Test
    void ofCalculaPendentesNaOrdemEBloqueio() {
        DependencyInfo info = DependencyInfo.of(9, TaskStatus.PENDING, List.of(3, 1, 2), Set.of(1));
        assertEquals(List.of(3, 1, 2), info.dependsOn());
        assertEquals(List.of(3, 2), info.pending());
        assertTrue(info.blocked());
    }

    @Test
    void tarefaFechadaOuSemPendenciasNaoEstaBloqueada() {
        assertFalse(DependencyInfo.of(9, TaskStatus.PENDING, List.of(1), Set.of(1)).blocked());
        assertFalse(DependencyInfo.of(9, TaskStatus.CANCELLED, List.of(1), Set.of()).blocked());
        assertFalse(DependencyInfo.of(9, TaskStatus.COMPLETED, List.of(1), Set.of()).blocked());
        assertFalse(DependencyInfo.of(9, TaskStatus.PENDING, List.of(), Set.of()).blocked());
    }

    @Test
    void recusaCombinacoesIncoerentes() {
        // pendente que não está em dependsOn
        assertThrows(IllegalArgumentException.class, () -> new DependencyInfo(1, List.of(2), List.of(3), true));
        // pendentes fora da ordem de dependsOn
        assertThrows(IllegalArgumentException.class, () -> new DependencyInfo(1, List.of(2, 3), List.of(3, 2), true));
        // bloqueada sem pendência
        assertThrows(IllegalArgumentException.class, () -> new DependencyInfo(1, List.of(2), List.of(), true));
        assertThrows(IllegalArgumentException.class, () -> new DependencyInfo(1, null, List.of(), false));
    }

    @Test
    void listasSaoCopiasImutaveis() {
        List<Integer> deps = new ArrayList<>(List.of(1, 2));
        DependencyInfo info = new DependencyInfo(5, deps, List.of(2), true);
        deps.add(3);
        assertEquals(List.of(1, 2), info.dependsOn());
        assertThrows(UnsupportedOperationException.class, () -> info.pending().add(4));
    }
}
