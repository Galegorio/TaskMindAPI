package com.taskmind.api.service;

import com.taskmind.api.domain.enums.TaskStatus;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Situação de uma tarefa em relação às dependências. Imutável e coerente: as regras abaixo valem na construção.
 *
 * <ul>
 *   <li>{@code pending} é subconjunto de {@code dependsOn}, na mesma ordem;
 *   <li>{@code blocked} só é verdadeiro se houver alguma dependência pendente.
 * </ul>
 *
 * <p>Para montar a partir dos dados gravados, use {@link #of}: ele calcula {@code pending} e {@code blocked}.
 *
 * @param id        a tarefa
 * @param dependsOn ids de que ela depende, na ordem declarada
 * @param pending   subconjunto de {@code dependsOn} ainda não concluído
 * @param blocked   se está bloqueada: aberta (não concluída nem cancelada) e com alguma dependência pendente
 */
public record DependencyInfo(int id, List<Integer> dependsOn, List<Integer> pending, boolean blocked) {

    public DependencyInfo {
        if (dependsOn == null || pending == null) {
            throw new IllegalArgumentException("dependsOn e pending são obrigatórios");
        }
        dependsOn = List.copyOf(dependsOn);
        pending = List.copyOf(pending);
        if (!isOrderedSubset(pending, dependsOn)) {
            throw new IllegalArgumentException(
                    "pending " + pending + " precisa ser subconjunto de dependsOn " + dependsOn + ", na mesma ordem");
        }
        if (blocked && pending.isEmpty()) {
            throw new IllegalArgumentException(
                    "a tarefa " + id + " não pode estar bloqueada sem dependências pendentes");
        }
    }

    /**
     * Calcula a situação a partir do que está gravado.
     *
     * @param id        a tarefa
     * @param status    estado gravado da tarefa
     * @param dependsOn suas dependências, na ordem declarada
     * @param completed ids das tarefas concluídas (o que não está aqui está pendente)
     */
    public static DependencyInfo of(int id, TaskStatus status, Collection<Integer> dependsOn, Set<Integer> completed) {
        List<Integer> all = List.copyOf(dependsOn);
        List<Integer> pending = all.stream().filter(d -> !completed.contains(d)).toList();
        boolean blocked = TaskStatus.effective(status, !pending.isEmpty()) == TaskStatus.BLOCKED;
        return new DependencyInfo(id, all, pending, blocked);
    }

    /** {@code sub} aparece em {@code all} na mesma ordem relativa (cada elemento uma vez). */
    private static boolean isOrderedSubset(List<Integer> sub, List<Integer> all) {
        int i = 0;
        for (Integer x : all) {
            if (i < sub.size() && sub.get(i).equals(x)) {
                i++;
            }
        }
        return i == sub.size();
    }
}
