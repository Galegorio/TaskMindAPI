package com.taskmind.api.domain.dependency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.domain.exception.CircularDependencyException;
import com.taskmind.api.domain.exception.InvalidDependencyException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DependencyGraphTest {

    /** Monta o mapa a partir de pares "tarefa", "dep1,dep2" (string vazia = sem dependências). */
    private static Map<String, List<String>> deps(String... pairs) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1].isEmpty() ? List.of() : List.of(pairs[i + 1].split(",")));
        }
        return m;
    }

    // ---------- validação na construção ----------

    @Test
    void grafoVazioEValido() {
        DependencyGraph<String> g = DependencyGraph.of(Map.of());
        assertEquals(List.of(), g.executionOrder());
        assertEquals(Set.of(), g.tasks());
    }

    @Test
    void rejeitaAutodependencia() {
        InvalidDependencyException e = assertThrows(InvalidDependencyException.class,
                () -> DependencyGraph.of(deps("A", "A")));
        assertTrue(e.getMessage().contains("si mesma"), e.getMessage());
    }

    @Test
    void rejeitaDependenciaInexistente() {
        InvalidDependencyException e = assertThrows(InvalidDependencyException.class,
                () -> DependencyGraph.of(deps("A", "X")));
        assertTrue(e.getMessage().contains("X") && e.getMessage().contains("não existe"), e.getMessage());
    }

    @Test
    void rejeitaDependenciaDuplicada() {
        InvalidDependencyException e = assertThrows(InvalidDependencyException.class,
                () -> DependencyGraph.of(deps("A", "", "B", "A,A")));
        assertTrue(e.getMessage().contains("mais de uma vez"), e.getMessage());
    }

    @Test
    void rejeitaNulos() {
        Map<String, List<String>> comListaNula = new LinkedHashMap<>();
        comListaNula.put("A", null);
        assertThrows(InvalidDependencyException.class, () -> DependencyGraph.of(comListaNula));
        Map<String, List<String>> comDepNula = new LinkedHashMap<>();
        List<String> lista = new ArrayList<>();
        lista.add(null);
        comDepNula.put("A", lista);
        assertThrows(InvalidDependencyException.class, () -> DependencyGraph.of(comDepNula));
        assertThrows(NullPointerException.class, () -> DependencyGraph.of(null));
    }

    // ---------- ordem de execução (Kahn) ----------

    @Test
    void ordemRespeitaDependenciasNoExemploClassico() {
        DependencyGraph<String> g = DependencyGraph.of(deps("P3", "P2", "P2", "P1", "P1", ""));
        assertEquals(List.of("P1", "P2", "P3"), g.executionOrder());
    }

    @Test
    void ordemEDeterministicaPelaInsercaoQuandoHaEmpate() {
        DependencyGraph<String> g = DependencyGraph.of(deps("C", "", "A", "", "B", "", "D", "A,B,C"));
        assertEquals(List.of("C", "A", "B", "D"), g.executionOrder());
    }

    @Test
    void diamanteTemTodasAsDependenciasAntes() {
        DependencyGraph<String> g = DependencyGraph.of(deps("D", "B,C", "B", "A", "C", "A", "A", ""));
        List<String> order = g.executionOrder();
        assertEquals("A", order.get(0));
        assertEquals("D", order.get(3));
        assertEquals(4, order.size());
    }

    @Test
    void resultadoDaOrdemEImutavel() {
        List<String> order = DependencyGraph.of(deps("A", "")).executionOrder();
        assertThrows(UnsupportedOperationException.class, () -> order.add("Z"));
    }

    // ---------- ciclos ----------

    @Test
    void detectaCicloSimplesComOCaminho() {
        DependencyGraph<String> g = DependencyGraph.of(deps("P1", "P3", "P2", "P1", "P3", "P2"));
        CircularDependencyException e = assertThrows(CircularDependencyException.class, g::executionOrder);
        List<String> cycle = e.cycle();
        assertEquals(cycle.get(0), cycle.get(cycle.size() - 1));
        assertEquals(4, cycle.size());
        assertEquals(Set.of("P1", "P2", "P3"), new HashSet<>(cycle));
        assertTrue(e.getMessage().contains(" -> "), e.getMessage());
    }

    @Test
    void cicloDeDoisNos() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "B", "B", "A"));
        CircularDependencyException e = assertThrows(CircularDependencyException.class, g::executionOrder);
        assertEquals(3, e.cycle().size());
    }

    @Test
    void cicloAtrasDeUmaCadeiaValidaEncontraSoOCiclo() {
        // Z depende de A (válido); A, B e C formam o ciclo; Y depende de Z.
        DependencyGraph<String> g = DependencyGraph.of(
                deps("Z", "A", "A", "B", "B", "C", "C", "A", "Y", "Z", "FREE", ""));
        CircularDependencyException e = assertThrows(CircularDependencyException.class, g::executionOrder);
        assertEquals(Set.of("A", "B", "C"), new HashSet<>(e.cycle()));
        assertEquals(4, e.cycle().size());
    }

    @Test
    void cadaParDoCaminhoDoCicloEUmaDependenciaReal() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "B", "B", "C", "C", "D", "D", "A,E", "E", ""));
        CircularDependencyException e = assertThrows(CircularDependencyException.class, g::executionOrder);
        List<String> c = e.cycle();
        for (int i = 0; i + 1 < c.size(); i++) {
            assertTrue(g.dependenciesOf(c.get(i)).contains(c.get(i + 1)), c.get(i) + " não depende de " + c.get(i + 1));
        }
    }

    @Test
    void codigosDeErroSaoEstaveis() {
        assertEquals("CIRCULAR_DEPENDENCY", CircularDependencyException.CODE);
        assertEquals("INVALID_DEPENDENCY", InvalidDependencyException.CODE);
    }

    // ---------- bloqueio e liberação ----------

    @Test
    void bloqueadasSaoAsAbertasComDependenciaNaoConcluida() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "A", "C", "A,B", "D", ""));
        assertEquals(Set.of("B", "C"), g.blockedTasks(Set.of()));
        assertEquals(Set.of("C"), g.blockedTasks(Set.of("A")));
        assertEquals(Set.of(), g.blockedTasks(Set.of("A", "B")));
    }

    @Test
    void tarefaConcluidaNuncaContaComoBloqueada() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "A"));
        assertEquals(Set.of(), g.blockedTasks(Set.of("B")));
    }

    @Test
    void pendingBlockersListaSoOQueFalta() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "", "C", "A,B"));
        assertEquals(Set.of("A", "B"), g.pendingBlockers("C", Set.of()));
        assertEquals(Set.of("B"), g.pendingBlockers("C", Set.of("A")));
        assertEquals(Set.of(), g.pendingBlockers("C", Set.of("A", "B")));
    }

    @Test
    void concluirLiberaSoQuemNaoTemOutroBloqueio() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "", "X", "A", "Y", "A,B", "Z", "A"));
        assertEquals(Set.of("X", "Z"), g.releasedBy("A", Set.of("A")));
        assertEquals(Set.of("Y"), g.releasedBy("B", Set.of("A", "B")));
    }

    @Test
    void concluirNaoLiberaDependenteJaConcluido() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "A"));
        assertEquals(Set.of(), g.releasedBy("A", Set.of("A", "B")));
    }

    @Test
    void consultasDeTarefaInexistenteFalhamComMensagemClara() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", ""));
        assertThrows(InvalidDependencyException.class, () -> g.dependenciesOf("X"));
        assertThrows(InvalidDependencyException.class, () -> g.dependentsOf("X"));
    }

    @Test
    void conjuntoDeConcluidasNuloFalhaComMensagemClara() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "A"));
        NullPointerException e = assertThrows(NullPointerException.class, () -> g.pendingBlockers("B", null));
        assertTrue(e.getMessage().contains("concluídas"), e.getMessage());
        assertThrows(NullPointerException.class, () -> g.blockedTasks(null));
        assertThrows(NullPointerException.class, () -> g.releasedBy("A", null));
    }

    // ---------- adicionar uma dependência a um grafo existente ----------

    @Test
    void novaDependenciaValidaPassa() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "", "C", "B"));
        g.validateNewDependency("A", "B");
        g.validateNewDependency("A", "C");
    }

    @Test
    void novaDependenciaQueFechariaCicloInformaOCaminho() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "A", "C", "B"));
        CircularDependencyException e = assertThrows(CircularDependencyException.class,
                () -> g.validateNewDependency("A", "C"));
        assertEquals(List.of("A", "C", "B", "A"), e.cycle());
    }

    @Test
    void novaDependenciaRejeitaAutoDuplicadaEInexistente() {
        DependencyGraph<String> g = DependencyGraph.of(deps("A", "", "B", "A"));
        assertThrows(InvalidDependencyException.class, () -> g.validateNewDependency("A", "A"));
        assertThrows(InvalidDependencyException.class, () -> g.validateNewDependency("B", "A"));
        assertThrows(InvalidDependencyException.class, () -> g.validateNewDependency("A", "X"));
        assertThrows(InvalidDependencyException.class, () -> g.validateNewDependency("X", "A"));
        assertThrows(InvalidDependencyException.class, () -> g.validateNewDependency(null, "A"));
    }

    // ---------- escala e propriedades ----------

    @Test
    void cadeiaLongaNaoEstouraAPilha() {
        int n = 200_000;
        Map<Integer, List<Integer>> m = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            m.put(i, i == 0 ? List.of() : List.of(i - 1));
        }
        DependencyGraph<Integer> g = DependencyGraph.of(m);
        List<Integer> order = g.executionOrder();
        assertEquals(n, order.size());
        assertEquals(0, order.get(0));
        assertEquals(n - 1, order.get(n - 1));
        // fecha o ciclo no fim: ainda iterativo
        m.put(0, List.of(n - 1));
        CircularDependencyException e = assertThrows(CircularDependencyException.class,
                () -> DependencyGraph.of(m).executionOrder());
        assertEquals(n + 1, e.cycle().size());
    }

    @Test
    void grafosAcicliclicosAleatoriosSempreGeramOrdemValida() {
        Random random = new Random(1234);
        for (int round = 0; round < 200; round++) {
            int n = 1 + random.nextInt(40);
            Map<Integer, List<Integer>> m = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                List<Integer> d = new ArrayList<>();
                for (int j = 0; j < i; j++) {
                    if (random.nextInt(5) == 0) {
                        d.add(j);
                    }
                }
                Collections.shuffle(d, random);
                m.put(i, d);
            }
            // embaralha a ordem de inserção das chaves: a validade não pode depender dela
            List<Integer> keys = new ArrayList<>(m.keySet());
            Collections.shuffle(keys, random);
            Map<Integer, List<Integer>> shuffled = new LinkedHashMap<>();
            keys.forEach(k -> shuffled.put(k, m.get(k)));

            List<Integer> order = DependencyGraph.of(shuffled).executionOrder();
            assertEquals(n, order.size());
            Map<Integer, Integer> position = new HashMap<>();
            for (int i = 0; i < order.size(); i++) {
                position.put(order.get(i), i);
            }
            assertEquals(n, position.size());
            for (Map.Entry<Integer, List<Integer>> e : shuffled.entrySet()) {
                for (int dep : e.getValue()) {
                    assertTrue(position.get(dep) < position.get(e.getKey()), dep + " deve vir antes de " + e.getKey());
                }
            }
        }
    }

    @Test
    void cicloPlantadoEmGrafoAleatorioSempreEDetectadoComCicloReal() {
        Random random = new Random(99);
        for (int round = 0; round < 200; round++) {
            int n = 3 + random.nextInt(30);
            Map<Integer, List<Integer>> m = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                List<Integer> d = new ArrayList<>();
                for (int j = 0; j < i; j++) {
                    if (random.nextInt(6) == 0) {
                        d.add(j);
                    }
                }
                m.put(i, d);
            }
            // planta um ciclo: 0 passa a depender de um nó alto que já alcança 0 por uma cadeia forçada
            int top = 1 + random.nextInt(n - 1);
            for (int i = 1; i <= top; i++) {
                List<Integer> d = new ArrayList<>(m.get(i));
                if (!d.contains(i - 1)) {
                    d.add(i - 1);
                }
                m.put(i, d);
            }
            m.put(0, new ArrayList<>(List.of(top)));

            DependencyGraph<Integer> g = DependencyGraph.of(m);
            CircularDependencyException e = assertThrows(CircularDependencyException.class, g::executionOrder);
            List<String> c = e.cycle();
            assertEquals(c.get(0), c.get(c.size() - 1));
            for (int i = 0; i + 1 < c.size(); i++) {
                assertTrue(g.dependenciesOf(Integer.parseInt(c.get(i))).contains(Integer.parseInt(c.get(i + 1))));
            }
        }
    }

    @Test
    void validateNewDependencyConcordaComExecutionOrder() {
        Random random = new Random(5);
        for (int round = 0; round < 150; round++) {
            int n = 2 + random.nextInt(15);
            Map<Integer, List<Integer>> m = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                List<Integer> d = new ArrayList<>();
                for (int j = 0; j < i; j++) {
                    if (random.nextInt(4) == 0) {
                        d.add(j);
                    }
                }
                m.put(i, d);
            }
            DependencyGraph<Integer> g = DependencyGraph.of(m);
            int a = random.nextInt(n);
            int b = random.nextInt(n);
            if (a == b || m.get(a).contains(b)) {
                continue;
            }
            boolean rejeitada;
            try {
                g.validateNewDependency(a, b);
                rejeitada = false;
            } catch (CircularDependencyException e) {
                rejeitada = true;
            }
            Map<Integer, List<Integer>> depois = new LinkedHashMap<>();
            m.forEach((k, v) -> depois.put(k, new ArrayList<>(v)));
            depois.get(a).add(b);
            boolean temCiclo;
            try {
                DependencyGraph.of(depois).executionOrder();
                temCiclo = false;
            } catch (CircularDependencyException e) {
                temCiclo = true;
            }
            assertEquals(temCiclo, rejeitada, "aresta " + a + " -> " + b);
            assertFalse(rejeitada && !temCiclo);
        }
    }
}
