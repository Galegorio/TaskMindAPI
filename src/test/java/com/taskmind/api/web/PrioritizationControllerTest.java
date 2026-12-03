package com.taskmind.api.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.enums.TaskStatus;
import java.time.Clock;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class PrioritizationControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    /** Relógio da aplicação nos testes: diferente de NOW, para distinguir "veio do pedido" de "veio do relógio". */
    private static final Instant CLOCK_NOW = Instant.parse("2026-12-03T08:00:00Z");

    private final PrioritizationController controller =
            new PrioritizationController(Clock.fixed(CLOCK_NOW, ZoneOffset.UTC));

    private static RankItem item(String id, int priority, Instant due) {
        return new RankItem(id, priority, null, T0, due, null);
    }

    private static RankRequest request(RankStrategy strategy, BigDecimal window, RankItem... items) {
        return new RankRequest(strategy, NOW, window, List.of(items));
    }

    @Test
    void padraoEContextualEEcoaEstrategiaEInstante() {
        RankResponse r = controller.rank(new RankRequest(null, NOW, null, List.of(
                item("calma", 5, NOW.plusSeconds(3600 * 5)), item("urgente", 1, NOW.plusSeconds(60 * 10)))));
        assertEquals(RankStrategy.CONTEXTUAL, r.strategy());
        assertEquals(NOW, r.now());
        assertEquals(List.of("urgente", "calma"), r.ranked());
    }

    @Test
    void basicIgnoraPrazoEMantemOrdemNosEmpates() {
        RankResponse r = controller.rank(request(RankStrategy.BASIC, null,
                item("b", 3, null), item("a", 3, null), item("c", 5, NOW.plusSeconds(10))));
        assertEquals(List.of("c", "b", "a"), r.ranked());
    }

    @Test
    void deadlineOrdenaPeloPrazo() {
        RankResponse r = controller.rank(request(RankStrategy.DEADLINE, null,
                item("semPrazo", 5, null), item("tarde", 5, NOW.plusSeconds(9000)),
                item("cedo", 1, NOW.plusSeconds(10))));
        assertEquals(List.of("cedo", "tarde", "semPrazo"), r.ranked());
    }

    @Test
    void janelaDeUrgenciaEConfiguravel() {
        RankItem importante = item("importante", 5, NOW.plusSeconds(60 * 100));
        RankItem quase = item("quase", 1, NOW.plusSeconds(60 * 90));
        assertEquals(List.of("importante", "quase"),
                controller.rank(request(RankStrategy.CONTEXTUAL, null, importante, quase)).ranked());
        assertEquals(List.of("quase", "importante"),
                controller.rank(request(RankStrategy.CONTEXTUAL, BigDecimal.valueOf(95), importante, quase)).ranked());
    }

    @Test
    void concluidasCanceladasEBloqueadasFicamDeFora() {
        RankResponse r = controller.rank(new RankRequest(RankStrategy.BASIC, NOW, null, List.of(
                new RankItem("done", 5, TaskStatus.COMPLETED, T0, null, null),
                new RankItem("cancelled", 5, TaskStatus.CANCELLED, T0, null, null),
                new RankItem("blocked", 5, TaskStatus.PENDING, T0, null, true),
                new RankItem("ok", 1, null, T0, null, false))));
        assertEquals(List.of("ok"), r.ranked());
    }

    @Test
    void idsRepetidosSaoRejeitados() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> controller.rank(request(RankStrategy.BASIC, null, item("a", 1, null), item("a", 2, null))));
        assertTrue(e.getMessage().contains("a"), e.getMessage());
    }

    @Test
    void listaVaziaDevolveListaVazia() {
        assertEquals(List.of(), controller.rank(request(RankStrategy.CONTEXTUAL, null)).ranked());
    }

    /** Sem {@code now} no pedido, vale o relógio da aplicação, e a resposta devolve o instante usado. */
    @Test
    void semInstanteUsaOAgoraEDevolveOInstanteUsado() {
        RankResponse r = controller.rank(new RankRequest(RankStrategy.CONTEXTUAL, null, null,
                List.of(item("a", 3, CLOCK_NOW.plusSeconds(60)))));
        assertEquals(CLOCK_NOW, r.now());
    }
}
