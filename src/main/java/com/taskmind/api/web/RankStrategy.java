package com.taskmind.api.web;

import com.taskmind.api.domain.prioritization.BasicPriorityStrategy;
import com.taskmind.api.domain.prioritization.ContextualPriorityStrategy;
import com.taskmind.api.domain.prioritization.DeadlinePriorityStrategy;
import com.taskmind.api.domain.prioritization.PrioritizationStrategy;
import java.time.Duration;

/** Estratégias disponíveis no POST /api/prioritization/rank. */
public enum RankStrategy {
    /** Prioridade decrescente; empates na ordem recebida. */
    BASIC,
    /** Prazo mais próximo primeiro; sem prazo por último. */
    DEADLINE,
    /** Urgentes, prioridade, prazo, criação e id (mesma ordem do TaskMindLogistics). */
    CONTEXTUAL;

    PrioritizationStrategy create(Duration urgentWindow) {
        return switch (this) {
            case BASIC -> BasicPriorityStrategy.INSTANCE;
            case DEADLINE -> DeadlinePriorityStrategy.INSTANCE;
            case CONTEXTUAL -> new ContextualPriorityStrategy(urgentWindow);
        };
    }
}
