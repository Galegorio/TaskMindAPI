package com.taskmind.api.domain.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class DomainExceptionTest {

    /** Subclasse mínima para exercitar as regras da base. */
    private static final class Sample extends DomainException {
        Sample(String code, Kind kind, String... keys) {
            super(code, kind, "msg");
            for (String key : keys) {
                addDetail(key, 1);
            }
        }
    }

    @Test
    void guardaCodigoTipoEDetalhesNaOrdem() {
        Sample e = new Sample("X", DomainException.Kind.INVALID, "z", "a", "m");
        assertEquals("X", e.code());
        assertEquals(DomainException.Kind.INVALID, e.kind());
        assertEquals(List.of("z", "a", "m"), List.copyOf(e.details().keySet()));
        assertThrows(UnsupportedOperationException.class, () -> e.details().put("b", 2));
    }

    @Test
    void detalheNaoSobrescreveCamposDaResposta() {
        for (String reserved : List.of("error", "code", "message")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Sample("X", DomainException.Kind.CONFLICT, reserved), reserved);
        }
    }

    @Test
    void rejeitaDetalheRepetidoVazioOuNulo() {
        assertThrows(IllegalArgumentException.class, () -> new Sample("X", DomainException.Kind.CONFLICT, "a", "a"));
        assertThrows(IllegalArgumentException.class, () -> new Sample("X", DomainException.Kind.CONFLICT, " "));
        assertThrows(IllegalArgumentException.class,
                () -> new DomainException("X", DomainException.Kind.CONFLICT, "m") {
                    {
                        addDetail("a", null);
                    }
                });
    }

    @Test
    void rejeitaCodigoVazioETipoNulo() {
        assertThrows(IllegalArgumentException.class, () -> new Sample(" ", DomainException.Kind.CONFLICT));
        assertThrows(NullPointerException.class, () -> new Sample("X", null));
    }

    @Test
    void subclassesReaisDeclaramCodigoETipoCertos() {
        assertEquals(DomainException.Kind.NOT_FOUND, new TaskNotFoundException(1).kind());
        assertEquals(DomainException.Kind.NOT_FOUND, new DependencyNotFoundException(1, 2).kind());
        assertEquals(DomainException.Kind.CONFLICT, new DuplicateTaskException(1).kind());
        assertEquals(DomainException.Kind.CONFLICT, new TaskHasDependentsException(1, List.of(2)).kind());
        assertEquals(DomainException.Kind.CONFLICT, new CircularDependencyException(List.of("1", "2", "1")).kind());
        assertEquals(DomainException.Kind.INVALID, InvalidDependencyException.unknownTask(1).kind());
        assertEquals(TaskNotFoundException.CODE, new TaskNotFoundException(1).code());
    }

    @Test
    void dependenciaInvalidaTrazMotivoEIdsQuandoHa() {
        InvalidDependencyException dup = InvalidDependencyException.alreadyDependsOn(2, 1);
        assertEquals(InvalidDependencyException.Reason.DUPLICATE, dup.reason());
        assertEquals("2 já depende de 1", dup.getMessage());
        assertEquals(List.of("reason", "taskId", "dependencyId"), List.copyOf(dup.details().keySet()));

        InvalidDependencyException self = InvalidDependencyException.selfDependency(3);
        assertEquals(List.of("reason", "taskId"), List.copyOf(self.details().keySet()));

        InvalidDependencyException nulo = InvalidDependencyException.nullValue("algo nulo");
        assertEquals(List.of("reason"), List.copyOf(nulo.details().keySet()));
        assertEquals(InvalidDependencyException.Reason.NULL_VALUE, nulo.reason());
    }

    @Test
    void exclusaoBloqueadaExigeDependentesEFalaNoSingular() {
        assertEquals("a tarefa 1 não pode ser excluída: a tarefa 2 depende dela (remova essas dependências antes)",
                new TaskHasDependentsException(1, List.of(2)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> new TaskHasDependentsException(1, null));
        assertThrows(IllegalArgumentException.class, () -> new TaskHasDependentsException(1, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new TaskHasDependentsException(1, java.util.Arrays.asList(2, null)));
    }
}
