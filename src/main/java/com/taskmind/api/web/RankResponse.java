package com.taskmind.api.web;

import java.time.Instant;
import java.util.List;

/**
 * Resultado do ranking: ids na ordem de execução. Concluídas, canceladas e bloqueadas ficam de fora.
 *
 * @param strategy estratégia aplicada
 * @param now      instante de referência usado (útil para reproduzir o resultado)
 * @param ranked   ids ordenados
 */
public record RankResponse(RankStrategy strategy, Instant now, List<String> ranked) {

    public RankResponse {
        ranked = List.copyOf(ranked);
    }
}
