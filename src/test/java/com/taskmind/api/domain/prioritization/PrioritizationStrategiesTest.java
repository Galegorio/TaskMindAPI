package com.taskmind.api.domain.prioritization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.Task;
import com.taskmind.api.domain.enums.TaskStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class PrioritizationStrategiesTest {

    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    private static Instant inMinutes(long m) {
        return NOW.plus(Duration.ofMinutes(m));
    }

    private static RankableTask task(String id, int priority, Instant due, long createdMinute) {
        return new RankableTask(id, priority, TaskStatus.PENDING, T0.plus(Duration.ofMinutes(createdMinute)), due,
                false);
    }

    private static List<String> ids(List<RankableTask> tasks) {
        return tasks.stream().map(RankableTask::id).toList();
    }

    // ---------- elegibilidade (vale para todas as estratégias) ----------

    private static List<PrioritizationStrategy> all() {
        return List.of(new BasicPriorityStrategy(), new DeadlinePriorityStrategy(), new ContextualPriorityStrategy());
    }

    @Test
    void concluidasCanceladasEBloqueadasNuncaAparecem() {
        List<RankableTask> tasks = List.of(
                new RankableTask("done", 5, TaskStatus.COMPLETED, T0, null, false),
                new RankableTask("cancelled", 5, TaskStatus.CANCELLED, T0, null, false),
                new RankableTask("blockedFlag", 5, TaskStatus.PENDING, T0, null, true),
                new RankableTask("blockedStatus", 5, TaskStatus.BLOCKED, T0, null, false),
                new RankableTask("ok", 1, TaskStatus.PENDING, T0, null, false),
                new RankableTask("running", 1, TaskStatus.IN_PROGRESS, T0, null, false));
        for (PrioritizationStrategy s : all()) {
            assertEquals(List.of("ok", "running"), ids(s.rank(tasks, NOW)), s.getClass().getSimpleName());
        }
    }

    @Test
    void listaVaziaDevolveListaVazia() {
        for (PrioritizationStrategy s : all()) {
            assertEquals(List.of(), s.rank(List.of(), NOW));
        }
    }

    @Test
    void listaNulaOuComElementoNuloELevantaErro() {
        List<RankableTask> comNulo = new ArrayList<>();
        comNulo.add(null);
        for (PrioritizationStrategy s : all()) {
            assertThrows(IllegalArgumentException.class, () -> s.rank(null, NOW));
            assertThrows(NullPointerException.class, () -> s.rank(comNulo, NOW));
        }
    }

    /** Contrato uniforme: quem recebe uma estratégia qualquer pode trocá-la sem rever o que passa em {@code now}. */
    @Test
    void nowNuloERecusadoPorTodasAsEstrategias() {
        List<RankableTask> tasks = List.of(task("a", 1, null, 0));
        for (PrioritizationStrategy s : all()) {
            assertThrows(IllegalArgumentException.class, () -> s.rank(tasks, null), s.getClass().getSimpleName());
            assertThrows(IllegalArgumentException.class, () -> s.rank(List.of(), null), s.getClass().getSimpleName());
        }
    }

    @Test
    void entradaNaoEModificadaEResultadoEImutavel() {
        List<RankableTask> input = new ArrayList<>(List.of(task("a", 1, null, 0), task("b", 5, null, 1)));
        List<RankableTask> copy = List.copyOf(input);
        for (PrioritizationStrategy s : all()) {
            List<RankableTask> out = s.rank(input, NOW);
            assertEquals(copy, input);
            assertThrows(UnsupportedOperationException.class, () -> out.add(task("x", 1, null, 0)));
        }
    }

    // ---------- Basic ----------

    @Test
    void basicOrdenaPorPrioridadeEMantemAOrdemDeEntradaNosEmpates() {
        List<RankableTask> tasks = List.of(task("9", 3, null, 5), task("3", 3, null, 4), task("7", 3, null, 3),
                task("1", 5, null, 2), task("8", 3, null, 1));
        assertEquals(List.of("1", "9", "3", "7", "8"), ids(new BasicPriorityStrategy().rank(tasks, NOW)));
    }

    @Test
    void basicReproduzOExemploDoEnunciadoOriginal() {
        // 101(p3) 102(p5) 103(p2, concluída) 104(p5) 105(p1)  =>  102, 104, 101, 105
        List<RankableTask> tasks = List.of(task("101", 3, null, 0), task("102", 5, null, 1),
                new RankableTask("103", 2, TaskStatus.COMPLETED, T0, null, false), task("104", 5, null, 3),
                task("105", 1, null, 4));
        assertEquals(List.of("102", "104", "101", "105"), ids(new BasicPriorityStrategy().rank(tasks, NOW)));
    }

    /** Oráculo independente (baldes por prioridade, na ordem de entrada) contra a Basic, em muitos dados. */
    @Test
    void basicCoincideComUmOraculoIndependenteEmMuitosDados() {
        Random rng = new Random(7);
        TaskStatus[] estados = TaskStatus.values();
        List<RankableTask> tasks = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            TaskStatus status = estados[rng.nextInt(estados.length)];
            tasks.add(new RankableTask(String.valueOf(i), 1 + rng.nextInt(5), status, T0, null, rng.nextInt(5) == 0));
        }
        List<String> esperado = new ArrayList<>();
        for (int prioridade = Task.MAX_PRIORITY; prioridade >= Task.MIN_PRIORITY; prioridade--) {
            for (RankableTask t : tasks) {
                if (!t.status().isClosed() && t.status() != TaskStatus.BLOCKED && !t.blocked()
                        && t.priority() == prioridade) {
                    esperado.add(t.id());
                }
            }
        }
        assertEquals(esperado, ids(BasicPriorityStrategy.INSTANCE.rank(tasks, NOW)));
    }

    @Test
    void basicIgnoraNowEPrazos() {
        // "late" está atrasada e "soon" vence logo, mas a Basic só olha prioridade e ordem de entrada
        List<RankableTask> tasks = List.of(task("a", 3, null, 9), task("late", 3, inMinutes(-60), 0),
                task("soon", 3, inMinutes(5), 1), task("top", 4, null, 2));
        List<String> esperado = List.of("top", "a", "late", "soon");
        assertEquals(esperado, ids(BasicPriorityStrategy.INSTANCE.rank(tasks, NOW)));
        assertEquals(esperado, ids(BasicPriorityStrategy.INSTANCE.rank(tasks, NOW.plus(Duration.ofDays(365)))));
    }

    // ---------- Deadline ----------

    @Test
    void deadlineOrdenaPeloPrazoMaisProximoEColocaSemPrazoPorUltimo() {
        List<RankableTask> tasks = List.of(task("semPrazo", 5, null, 0), task("tarde", 5, inMinutes(500), 1),
                task("cedo", 1, inMinutes(10), 2), task("atrasada", 1, inMinutes(-5), 3));
        assertEquals(List.of("atrasada", "cedo", "tarde", "semPrazo"),
                ids(new DeadlinePriorityStrategy().rank(tasks, NOW)));
    }

    @Test
    void deadlineDesempataPorPrioridadeCriacaoEId() {
        Instant due = inMinutes(60);
        List<RankableTask> tasks = List.of(task("b", 3, due, 5), task("a", 3, due, 5), task("c", 3, due, 1),
                task("d", 4, due, 9));
        assertEquals(List.of("d", "c", "a", "b"), ids(new DeadlinePriorityStrategy().rank(tasks, NOW)));
    }

    /** O prazo é absoluto: {@code now} não muda a ordem. */
    @Test
    void deadlineIgnoraNow() {
        List<RankableTask> tasks = List.of(task("semPrazo", 5, null, 0), task("tarde", 1, inMinutes(500), 1),
                task("atrasada", 1, inMinutes(-5), 2));
        List<String> esperado = List.of("atrasada", "tarde", "semPrazo");
        assertEquals(esperado, ids(DeadlinePriorityStrategy.INSTANCE.rank(tasks, NOW)));
        assertEquals(esperado, ids(DeadlinePriorityStrategy.INSTANCE.rank(tasks, NOW.plus(Duration.ofDays(365)))));
    }

    // ---------- Contextual ----------

    @Test
    void contextualColocaUrgentesAntesMesmoComPrioridadeMenor() {
        List<RankableTask> tasks =
                List.of(task("importante", 5, inMinutes(300), 0), task("urgente", 1, inMinutes(20), 1));
        assertEquals(List.of("urgente", "importante"), ids(new ContextualPriorityStrategy().rank(tasks, NOW)));
    }

    @Test
    void contextualTrataAtrasadaComoUrgente() {
        List<RankableTask> tasks =
                List.of(task("normal", 5, inMinutes(300), 0), task("atrasada", 1, inMinutes(-90), 1));
        assertEquals(List.of("atrasada", "normal"), ids(new ContextualPriorityStrategy().rank(tasks, NOW)));
    }

    @Test
    void limiteDaJanelaEInclusivo() {
        RankableTask noLimite = task("limite", 1, inMinutes(30), 0);
        RankableTask logoDepois = task("depois", 1, NOW.plus(Duration.ofMinutes(30)).plusSeconds(1), 1);
        assertTrue(Urgency.isUrgent(noLimite, NOW, Duration.ofMinutes(30)));
        assertFalse(Urgency.isUrgent(logoDepois, NOW, Duration.ofMinutes(30)));
    }

    @Test
    void contextualOrdenaPorPrioridadeDepoisPrazoDepoisCriacaoDepoisId() {
        List<RankableTask> tasks = List.of(
                task("e", 3, inMinutes(200), 7),
                task("d", 3, inMinutes(200), 7),
                task("c", 3, inMinutes(200), 2),
                task("b", 3, inMinutes(100), 9),
                task("semPrazo", 3, null, 0),
                task("a", 4, null, 9));
        assertEquals(List.of("a", "b", "c", "d", "e", "semPrazo"),
                ids(new ContextualPriorityStrategy().rank(tasks, NOW)));
    }

    @Test
    void contextualDesempataPorCriacaoAntesDoId() {
        // "z" foi criada antes de "a": a criação decide, o id só entra se ainda houver empate.
        List<RankableTask> tasks = List.of(task("a", 3, inMinutes(100), 9), task("z", 3, inMinutes(100), 1));
        assertEquals(List.of("z", "a"), ids(new ContextualPriorityStrategy().rank(tasks, NOW)));
    }

    @Test
    void semPrazoNuncaEUrgente() {
        List<RankableTask> tasks = List.of(task("semPrazo", 5, null, 0), task("urgente", 1, inMinutes(1), 1));
        assertEquals(List.of("urgente", "semPrazo"), ids(new ContextualPriorityStrategy().rank(tasks, NOW)));
    }

    @Test
    void janelaConfiguravelMudaOResultado() {
        List<RankableTask> tasks =
                List.of(task("importante", 5, inMinutes(300), 0), task("quase", 1, inMinutes(100), 1));
        assertEquals(List.of("importante", "quase"), ids(new ContextualPriorityStrategy().rank(tasks, NOW)));
        assertEquals(List.of("quase", "importante"),
                ids(new ContextualPriorityStrategy(Duration.ofMinutes(120)).rank(tasks, NOW)));
    }

    @Test
    void janelaZeroSoConsideraUrgenteQuemJaVenceu() {
        ContextualPriorityStrategy s = new ContextualPriorityStrategy(Duration.ZERO);
        List<RankableTask> tasks = List.of(task("futuro", 5, inMinutes(1), 0), task("agora", 1, NOW, 1));
        assertEquals(List.of("agora", "futuro"), ids(s.rank(tasks, NOW)));
    }

    @Test
    void janelaInvalidaEInstanteNuloSaoRejeitados() {
        assertThrows(IllegalArgumentException.class, () -> new ContextualPriorityStrategy(null));
        assertThrows(IllegalArgumentException.class, () -> new ContextualPriorityStrategy(Duration.ofMinutes(-1)));
        assertThrows(IllegalArgumentException.class, () -> new ContextualPriorityStrategy().rank(List.of(), null));
    }

    @Test
    void janelaPadraoEIgualADoLogistics() {
        assertEquals(Duration.ofMinutes(30), Urgency.DEFAULT_WINDOW);
    }

    // ---------- atrasadas ----------

    @Test
    void atrasadaExigePrazoVencidoEAindaAberta() {
        assertTrue(Urgency.isOverdue(task("a", 1, inMinutes(-1), 0), NOW));
        assertFalse(Urgency.isOverdue(task("b", 1, NOW, 0), NOW));
        assertFalse(Urgency.isOverdue(task("c", 1, null, 0), NOW));
        assertFalse(Urgency.isOverdue(
                new RankableTask("d", 1, TaskStatus.COMPLETED, T0, inMinutes(-10), false), NOW));
        assertFalse(Urgency.isOverdue(
                new RankableTask("e", 1, TaskStatus.CANCELLED, T0, inMinutes(-10), false), NOW));
    }

    // ---------- propriedades (aleatórias com semente fixa) ----------

    @Test
    void contextualEDeterministicaIndependenteDaOrdemDeEntrada() {
        Random random = new Random(42);
        ContextualPriorityStrategy strategy = new ContextualPriorityStrategy();
        for (int round = 0; round < 200; round++) {
            List<RankableTask> tasks = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                Instant due = random.nextInt(4) == 0 ? null : inMinutes(random.nextInt(400) - 100);
                // ids únicos: sem empate total, a ordem completa é determinada só pelos dados
                tasks.add(task(String.format("t%03d", i), 1 + random.nextInt(5), due, random.nextInt(20)));
            }
            List<RankableTask> expected = strategy.rank(tasks, NOW);
            for (int k = 0; k < 3; k++) {
                List<RankableTask> shuffled = new ArrayList<>(tasks);
                Collections.shuffle(shuffled, random);
                assertEquals(expected, strategy.rank(shuffled, NOW));
            }
        }
    }

    @Test
    void contextualRespeitaOsCriteriosEmParesAdjacentes() {
        Random random = new Random(7);
        Duration window = Urgency.DEFAULT_WINDOW;
        ContextualPriorityStrategy strategy = new ContextualPriorityStrategy(window);
        for (int round = 0; round < 100; round++) {
            List<RankableTask> tasks = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                Instant due = random.nextInt(3) == 0 ? null : inMinutes(random.nextInt(200) - 50);
                tasks.add(task("t" + i, 1 + random.nextInt(5), due, random.nextInt(50)));
            }
            List<RankableTask> out = strategy.rank(tasks, NOW);
            assertEquals(tasks.size(), out.size());
            for (int i = 0; i + 1 < out.size(); i++) {
                RankableTask x = out.get(i);
                RankableTask y = out.get(i + 1);
                boolean ux = Urgency.isUrgent(x, NOW, window);
                boolean uy = Urgency.isUrgent(y, NOW, window);
                assertFalse(!ux && uy, "urgente depois de não urgente");
                if (ux == uy) {
                    assertTrue(x.priority() >= y.priority(), "prioridade fora de ordem");
                }
            }
        }
    }

    // ---------- RankableTask ----------

    @Test
    void rankableTaskValidaOsCampos() {
        assertThrows(IllegalArgumentException.class,
                () -> new RankableTask(" ", 3, TaskStatus.PENDING, T0, null, false));
        assertThrows(IllegalArgumentException.class,
                () -> new RankableTask(null, 3, TaskStatus.PENDING, T0, null, false));
        assertThrows(IllegalArgumentException.class,
                () -> new RankableTask("a", 0, TaskStatus.PENDING, T0, null, false));
        assertThrows(IllegalArgumentException.class,
                () -> new RankableTask("a", 6, TaskStatus.PENDING, T0, null, false));
        assertThrows(IllegalArgumentException.class,
                () -> new RankableTask("a", 3, null, T0, null, false));
        assertThrows(IllegalArgumentException.class,
                () -> new RankableTask("a", 3, TaskStatus.PENDING, null, null, false));
    }

    /** Uma escala só: o ranking aceita exatamente as prioridades que uma tarefa cadastrada aceita. */
    @Test
    void rankableTaskUsaAMesmaEscalaDePrioridadeQueTask() {
        for (int p = Task.MIN_PRIORITY - 1; p <= Task.MAX_PRIORITY + 1; p++) {
            int priority = p;
            boolean taskAceita = aceita(() -> new Task(1, "t", priority, false));
            boolean rankableAceita = aceita(() -> new RankableTask("a", priority, TaskStatus.PENDING, T0, null, false));
            assertEquals(taskAceita, rankableAceita, "priority " + p);
            assertEquals(p >= Task.MIN_PRIORITY && p <= Task.MAX_PRIORITY, rankableAceita, "priority " + p);
        }
    }

    private static boolean aceita(Runnable construtor) {
        try {
            construtor.run();
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Test
    void janelaQuePassaDoMaiorInstanteTornaTodoPrazoUrgente() {
        Duration enorme = Duration.ofSeconds(Long.MAX_VALUE);
        assertTrue(Urgency.isUrgent(task("x", 1, Instant.parse("2999-01-01T00:00:00Z"), 0), NOW, enorme));
        assertFalse(Urgency.isUrgent(task("y", 1, null, 0), NOW, enorme));
        assertEquals(List.of("x", "y"), ids(new ContextualPriorityStrategy(enorme).rank(
                List.of(task("y", 5, null, 0), task("x", 1, Instant.parse("2999-01-01T00:00:00Z"), 0)), NOW)));
    }

    @Test
    void janelaAceitaMinutosDecimaisComPrecisaoDeNanossegundo() {
        assertEquals(Duration.ofSeconds(30), Urgency.windowOfMinutes(new java.math.BigDecimal("0.5")));
        assertEquals(Duration.ofSeconds(6), Urgency.windowOfMinutes(new java.math.BigDecimal("0.1")));
        assertEquals(Duration.ofMinutes(30), Urgency.windowOfMinutes(new java.math.BigDecimal("30.0")));
        assertEquals(Duration.ofNanos(60), Urgency.windowOfMinutes(new java.math.BigDecimal("0.000000001")));
        assertEquals(Duration.ZERO, Urgency.windowOfMinutes(java.math.BigDecimal.ZERO));
        assertEquals(Duration.ofMinutes(45), Urgency.windowOfMinutes(45));
    }

    @Test
    void janelaDecimalRecusaValoresAbsurdosSemFazerConta() {
        assertThrows(IllegalArgumentException.class, () -> Urgency.windowOfMinutes((java.math.BigDecimal) null));
        assertThrows(IllegalArgumentException.class, () -> Urgency.windowOfMinutes(new java.math.BigDecimal("-0.1")));
        // expoentes enormes: recusados na comparação, antes de qualquer conta cara
        assertThrows(IllegalArgumentException.class,
                () -> Urgency.windowOfMinutes(new java.math.BigDecimal("1E+999999999")));
        assertThrows(IllegalArgumentException.class,
                () -> Urgency.windowOfMinutes(new java.math.BigDecimal("1E-999999999")));
        assertEquals(Duration.ofSeconds(Urgency.MAX_WINDOW_MINUTES.longValueExact() * 60),
                Urgency.windowOfMinutes(Urgency.MAX_WINDOW_MINUTES));
    }

    @Test
    void janelaEmMinutosRecusaNegativaEGrandeDemais() {
        assertEquals(Duration.ofMinutes(30), Urgency.windowOfMinutes(30));
        assertThrows(IllegalArgumentException.class, () -> Urgency.windowOfMinutes(-1));
        assertThrows(IllegalArgumentException.class, () -> Urgency.windowOfMinutes(Long.MAX_VALUE));
    }

    @Test
    void urgenteEAtrasadaSoValemParaTarefasAbertas() {
        Instant vencido = inMinutes(-10);
        for (TaskStatus status : TaskStatus.values()) {
            RankableTask t = new RankableTask("t", 3, status, T0, vencido, false);
            boolean aberta = !status.isClosed();
            assertEquals(aberta, Urgency.isUrgent(t, NOW, Urgency.DEFAULT_WINDOW), status.name());
            assertEquals(aberta, Urgency.isOverdue(t, NOW), status.name());
        }
    }

    @Test
    void urgenteEAtrasadaRecusamNowNuloDoMesmoJeito() {
        RankableTask t = task("t", 3, inMinutes(-10), 0);
        assertThrows(IllegalArgumentException.class, () -> Urgency.isUrgent(t, null, Urgency.DEFAULT_WINDOW));
        assertThrows(IllegalArgumentException.class, () -> Urgency.isOverdue(t, null));
    }
}
