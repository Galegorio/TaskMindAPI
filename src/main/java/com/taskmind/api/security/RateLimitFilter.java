package com.taskmind.api.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limite de requisições por cliente nas rotas {@code /api/**}: um balde de fichas por usuário autenticado
 * ({@code sub} do token) ou, sem token, por endereço IP. Cada requisição gasta uma ficha; o balde enche
 * {@code taskmind.rate-limit.refill-per-second} fichas por segundo até {@code taskmind.rate-limit.capacity}. Balde
 * vazio: {@code 429} com {@code Retry-After}.
 *
 * <p>Roda depois do Spring Security, para usar o usuário já validado (um token falso não escolhe o balde). O IP é o
 * da conexão: atrás de um proxy, configure {@code server.forward-headers-strategy} para ele vir do proxy confiável.
 *
 * <p>Onde ficam os baldes ({@code taskmind.rate-limit.store}): {@code memory} (padrão), na instância, de modo que com N
 * instâncias o limite efetivo é N vezes o configurado; {@code database}, no PostgreSQL ({@link DatabaseRateLimiter}),
 * um limite só para todas as instâncias, ao custo de uma escrita por requisição.
 */
@Component
public final class RateLimitFilter extends OncePerRequestFilter {

    /** Acima disto, baldes cheios (clientes inativos) são descartados, para a memória não crescer sem limite. */
    static final int MAX_TRACKED_CLIENTS = 100_000;

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final boolean enabled;
    private final double capacity;
    private final double refillPerNano;
    private final LongSupplier nanoTime;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final DatabaseRateLimiter database;

    @Autowired
    public RateLimitFilter(@Value("${taskmind.rate-limit.enabled:true}") boolean enabled,
            @Value("${taskmind.rate-limit.capacity:120}") int capacity,
            @Value("${taskmind.rate-limit.refill-per-second:20}") double refillPerSecond,
            @Value("${taskmind.rate-limit.store:memory}") String store, ObjectProvider<JdbcClient> jdbc) {
        this(enabled, capacity, refillPerSecond, System::nanoTime, switch (store) {
            case "memory" -> null;
            case "database" -> jdbc.getObject();
            default -> throw new IllegalArgumentException("taskmind.rate-limit.store: use memory ou database");
        });
    }

    RateLimitFilter(boolean enabled, int capacity, double refillPerSecond, LongSupplier nanoTime) {
        this(enabled, capacity, refillPerSecond, nanoTime, null);
    }

    RateLimitFilter(boolean enabled, int capacity, double refillPerSecond, LongSupplier nanoTime, JdbcClient jdbc) {
        if (capacity < 1 || !(refillPerSecond > 0)) {
            throw new IllegalArgumentException("capacity >= 1 e refill-per-second > 0");
        }
        this.enabled = enabled;
        this.capacity = capacity;
        this.refillPerNano = refillPerSecond / NANOS_PER_SECOND;
        this.nanoTime = nanoTime;
        this.database = jdbc == null ? null : new DatabaseRateLimiter(jdbc, capacity, refillPerSecond, nanoTime);
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !enabled || !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        long waitNanos = take(clientKey(request));
        if (waitNanos > 0) {
            long retryAfter = Math.max(1, (waitNanos + NANOS_PER_SECOND - 1) / NANOS_PER_SECOND);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(retryAfter));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"error\":\"TooManyRequests\",\"code\":\"RATE_LIMITED\","
                    + "\"message\":\"limite de requisições excedido; tente de novo em " + retryAfter + " s\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    static String clientKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof Jwt jwt) {
            return "sub:" + jwt.getSubject();
        }
        return "ip:" + request.getRemoteAddr();
    }

    /** Gasta uma ficha do balde do cliente. @return 0 se havia ficha; senão, quanto falta (ns) para a próxima */
    long take(String key) {
        if (database != null) {
            return database.take(key);
        }
        long now = nanoTime.getAsLong();
        if (buckets.size() >= MAX_TRACKED_CLIENTS) {
            buckets.values().removeIf(b -> b.isFull(now));
        }
        return buckets.computeIfAbsent(key, k -> new Bucket(capacity, now)).take(now);
    }

    int trackedClients() {
        return buckets.size();
    }

    /** Balde de um cliente. Sincronizado nele mesmo: clientes diferentes não disputam lock. */
    private final class Bucket {
        private double tokens;
        private long updatedAt;

        Bucket(double tokens, long now) {
            this.tokens = tokens;
            this.updatedAt = now;
        }

        synchronized long take(long now) {
            refill(now);
            if (tokens >= 1) {
                tokens -= 1;
                return 0;
            }
            return (long) Math.ceil((1 - tokens) / refillPerNano);
        }

        synchronized boolean isFull(long now) {
            refill(now);
            return tokens >= capacity;
        }

        private void refill(long now) {
            long elapsed = Math.max(0, now - updatedAt);
            tokens = Math.min(capacity, tokens + elapsed * refillPerNano);
            updatedAt = now;
        }
    }
}
