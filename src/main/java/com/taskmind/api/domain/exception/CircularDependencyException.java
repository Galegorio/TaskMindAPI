package com.taskmind.api.domain.exception;

import java.util.List;
import java.util.Objects;

/**
 * As dependências formam um ciclo. {@link #cycle()} traz o caminho, com o primeiro elemento repetido no fim:
 * {@code [A, B, C, A]} significa "A depende de B, que depende de C, que depende de A".
 */
public class CircularDependencyException extends DomainException {

    public static final String CODE = "CIRCULAR_DEPENDENCY";

    private final List<String> cycle;

    /**
     * @param cycle caminho fechado (primeiro elemento repetido no fim), com pelo menos dois elementos e sem nulos
     * @throws IllegalArgumentException se o caminho não estiver nesse formato (erro de programação de quem chama)
     */
    public CircularDependencyException(List<String> cycle) {
        super(CODE, Kind.CONFLICT, "dependência circular: " + String.join(" -> ", requireClosedCycle(cycle)));
        this.cycle = List.copyOf(cycle);
        addDetail("cycle", this.cycle);
    }

    /** Caminho do ciclo, imutável. */
    public List<String> cycle() {
        return cycle;
    }

    /** Roda antes de {@code super}: garante o formato que o Javadoc da classe promete a quem lê {@link #cycle()}. */
    private static List<String> requireClosedCycle(List<String> cycle) {
        // contains(null) lançaria NPE em listas de List.of; por isso o anyMatch
        if (cycle == null || cycle.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("o caminho do ciclo não pode ser nulo nem ter elementos nulos");
        }
        if (cycle.size() < 2 || !cycle.get(0).equals(cycle.get(cycle.size() - 1))) {
            throw new IllegalArgumentException(
                    "o caminho do ciclo precisa ser fechado (primeiro elemento repetido no fim): " + cycle);
        }
        return cycle;
    }
}
