package com.taskmind.api.web;

import com.taskmind.api.service.DependencyInfo;
import java.util.List;

/**
 * Dependências de uma tarefa como a API as devolve. Separado de {@link DependencyInfo} pelo mesmo motivo que
 * {@link TaskResponse} é separado do modelo: o contrato HTTP não muda quando o serviço muda.
 *
 * @param id        a tarefa
 * @param dependsOn ids de que ela depende, na ordem declarada
 * @param pending   os que ainda não foram concluídos
 * @param blocked   a tarefa está aberta e tem alguma dependência pendente
 */
public record DependencyResponse(int id, List<Integer> dependsOn, List<Integer> pending, boolean blocked) {

    public DependencyResponse {
        dependsOn = List.copyOf(dependsOn);
        pending = List.copyOf(pending);
    }

    static DependencyResponse from(DependencyInfo info) {
        return new DependencyResponse(info.id(), info.dependsOn(), info.pending(), info.blocked());
    }
}
