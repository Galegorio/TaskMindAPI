package com.taskmind.api.domain.prioritization;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;

/**
 * Regras de urgência e atraso, compartilhadas pelas estratégias e pelos endpoints de urgentes e atrasadas.
 *
 * <p>As duas regras seguem os mesmos princípios: só valem para tarefas <b>abertas</b> (concluída ou cancelada não é
 * urgente nem atrasada), tarefa sem prazo nunca entra, e {@code now} é obrigatório. A fronteira é a mesma nas duas:
 * prazo igual a {@code now} já é urgente, mas ainda não está atrasado.
 */
public final class Urgency {

    /** Janela de urgência padrão, igual à do TaskMindLogistics (30 minutos). */
    public static final Duration DEFAULT_WINDOW = Duration.ofMinutes(30);

    /**
     * Maior janela aceita, em minutos: o limite de um {@link Duration} (em segundos) convertido. Na prática, "todo
     * prazo é urgente"; o teto existe para recusar números absurdos antes de qualquer conta com eles.
     */
    public static final BigDecimal MAX_WINDOW_MINUTES = BigDecimal.valueOf(Long.MAX_VALUE / 60);

    /**
     * Casas decimais aceitas nos minutos. Doze casas já ficam abaixo do nanossegundo (1 min = 6·10¹⁰ ns); mais que
     * isso não muda o resultado e só custaria processamento.
     */
    public static final int MAX_WINDOW_SCALE = 12;

    private static final BigDecimal NANOS_PER_MINUTE = BigDecimal.valueOf(60_000_000_000L);
    private static final BigInteger NANOS_PER_SECOND = BigInteger.valueOf(1_000_000_000L);

    private Urgency() {
    }

    /** Como {@link #windowOfMinutes(BigDecimal)}, para minutos inteiros. */
    public static Duration windowOfMinutes(long minutes) {
        return windowOfMinutes(BigDecimal.valueOf(minutes));
    }

    /**
     * Janela de {@code minutes} minutos, para quem recebe o valor de fora (ex.: corpo ou parâmetro da API). Aceita
     * frações (ex.: {@code 0.5} = 30 segundos), como o TaskMindLogistics, que mede a janela em minutos decimais. A
     * conversão é exata até o nanossegundo (arredondamento meio para cima abaixo disso).
     *
     * @throws IllegalArgumentException nulo, negativo, acima de {@link #MAX_WINDOW_MINUTES} ou com mais de
     *                                  {@link #MAX_WINDOW_SCALE} casas decimais
     */
    public static Duration windowOfMinutes(BigDecimal minutes) {
        if (minutes == null) {
            throw new IllegalArgumentException("a janela de urgência é obrigatória");
        }
        if (minutes.signum() < 0) {
            throw new IllegalArgumentException("a janela de urgência não pode ser negativa");
        }
        // as duas checagens abaixo vêm antes de qualquer conta: barram expoentes gigantes (ex.: 1E+999999999)
        if (minutes.compareTo(MAX_WINDOW_MINUTES) > 0) {
            throw new IllegalArgumentException("a janela de urgência é grande demais: " + minutes.toEngineeringString()
                    + " minutos (máximo " + MAX_WINDOW_MINUTES + ")");
        }
        if (minutes.scale() > MAX_WINDOW_SCALE) {
            throw new IllegalArgumentException("a janela de urgência aceita até " + MAX_WINDOW_SCALE
                    + " casas decimais");
        }
        BigInteger[] secondsAndNanos = minutes.multiply(NANOS_PER_MINUTE).setScale(0, RoundingMode.HALF_UP)
                .toBigInteger().divideAndRemainder(NANOS_PER_SECOND);
        return Duration.ofSeconds(secondsAndNanos[0].longValueExact(), secondsAndNanos[1].longValue());
    }

    /**
     * Urgente: está aberta, tem prazo e ele vence em até {@code window} a partir de {@code now}. Tarefas com prazo já
     * vencido também são urgentes.
     *
     * @throws IllegalArgumentException {@code now} nulo, ou janela nula ou negativa
     */
    public static boolean isUrgent(RankableTask task, Instant now, Duration window) {
        Instant limit = urgencyLimit(now, window);
        return !task.status().isClosed() && isDueBy(task, limit);
    }

    /**
     * Último instante que ainda conta como urgente: {@code now + window}. Se a soma passar do maior instante
     * representável, vale {@link Instant#MAX}: com uma janela desse tamanho, todo prazo é urgente.
     */
    static Instant urgencyLimit(Instant now, Duration window) {
        requireNow(now);
        requireWindow(window);
        try {
            return now.plus(window);
        } catch (DateTimeException | ArithmeticException e) {
            return Instant.MAX;
        }
    }

    /**
     * Tem prazo e ele vence até {@code limit} (inclusive). Não olha o estado: é a peça usada dentro do comparador da
     * {@link ContextualPriorityStrategy}, que só recebe tarefas elegíveis.
     */
    static boolean isDueBy(RankableTask task, Instant limit) {
        return task.dueAt() != null && !task.dueAt().isAfter(limit);
    }

    /**
     * Atrasada: está aberta e tem prazo estritamente anterior a {@code now}. Bloqueada também conta: atrasada é
     * atrasada mesmo sem poder andar.
     *
     * @throws IllegalArgumentException {@code now} nulo
     */
    public static boolean isOverdue(RankableTask task, Instant now) {
        requireNow(now);
        return task.dueAt() != null && task.dueAt().isBefore(now) && !task.status().isClosed();
    }

    private static void requireNow(Instant now) {
        if (now == null) {
            throw new IllegalArgumentException("o instante de referência não pode ser nulo");
        }
    }

    static void requireWindow(Duration window) {
        if (window == null || window.isNegative()) {
            throw new IllegalArgumentException("a janela de urgência não pode ser nula nem negativa");
        }
    }
}
