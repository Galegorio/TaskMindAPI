package com.taskmind.api.domain.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CircularDependencyExceptionTest {

    @Test
    void mensagemECaminhoDoCiclo() {
        CircularDependencyException e = new CircularDependencyException(List.of("A", "B", "C", "A"));
        assertEquals("dependência circular: A -> B -> C -> A", e.getMessage());
        assertEquals(List.of("A", "B", "C", "A"), e.cycle());
    }

    @Test
    void caminhoEUmaCopiaImutavel() {
        List<String> original = new ArrayList<>(List.of("1", "2", "1"));
        CircularDependencyException e = new CircularDependencyException(original);
        original.add("3");
        assertEquals(List.of("1", "2", "1"), e.cycle());
        assertThrows(UnsupportedOperationException.class, () -> e.cycle().add("4"));
    }

    @Test
    void rejeitaCaminhoQueNaoEUmCicloFechado() {
        assertThrows(IllegalArgumentException.class, () -> new CircularDependencyException(null));
        assertThrows(IllegalArgumentException.class, () -> new CircularDependencyException(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new CircularDependencyException(List.of("A")));
        assertThrows(IllegalArgumentException.class, () -> new CircularDependencyException(List.of("A", "B")));
        assertThrows(IllegalArgumentException.class,
                () -> new CircularDependencyException(Arrays.asList("A", null, "A")));
    }
}
