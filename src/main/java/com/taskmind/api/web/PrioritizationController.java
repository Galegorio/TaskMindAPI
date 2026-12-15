package com.taskmind.api.web;

import com.taskmind.api.domain.prioritization.RankableTask;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Priorização sem persistência: recebe uma coleção, devolve a ordem e não grava nada. */
@Tag(name = "Priorização", description = "Ordena uma coleção recebida, sem gravar nada")
@RestController
@RequestMapping("/api")
public class PrioritizationController {

    private final Clock clock;

    /** @param clock relógio único da aplicação: dá o {@code now} quando o pedido não informa um */
    public PrioritizationController(Clock clock) {
        this.clock = clock;
    }

    /** Também em {@code /api/v1/prioritization/rank}, que exige token como todo o v1. */
    @PostMapping({"/prioritization/rank", "/v1/prioritization/rank"})
    public RankResponse rank(@Valid @RequestBody RankRequest request) {
        RankStrategy strategy = request.strategyOrDefault();
        Instant now = request.nowOr(clock.instant());
        List<RankableTask> ranked = strategy.create(request.windowOrDefault()).rank(request.toRankable(), now);
        return new RankResponse(strategy, now, ranked.stream().map(RankableTask::id).toList());
    }
}
