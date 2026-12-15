package com.taskmind.api.security;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Baldes de fichas na tabela {@code rate_limit_buckets} (migração {@code V5}): o limite vale para todas as instâncias
 * da API juntas. Cada requisição é um {@code INSERT ... ON CONFLICT DO UPDATE} atômico, que trava só a linha do
 * cliente; o reabastecimento é calculado pelo relógio do banco, o mesmo para todas as instâncias.
 *
 * <p>Se o banco falhar, a requisição passa (o limite é proteção, não pode derrubar a API) e o erro é registrado no
 * máximo uma vez por minuto. Linhas paradas há mais tempo do que um balde leva para encher equivalem a baldes cheios
 * e são apagadas a cada {@link #CLEANUP_INTERVAL_NANOS}.
 */
final class DatabaseRateLimiter {

    static final long CLEANUP_INTERVAL_NANOS = 300_000_000_000L;
    private static final long WARN_INTERVAL_NANOS = 60_000_000_000L;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    private static final Logger LOG = LoggerFactory.getLogger(DatabaseRateLimiter.class);

    private static final String TAKE = """
            INSERT INTO rate_limit_buckets AS b (client_key, tokens, updated_at)
            VALUES (:key, :capacity - 1, clock_timestamp())
            ON CONFLICT (client_key) DO UPDATE SET
                tokens = LEAST(:capacity,
                        b.tokens + EXTRACT(EPOCH FROM clock_timestamp() - b.updated_at) * :rate) - 1,
                updated_at = clock_timestamp()
            WHERE LEAST(:capacity, b.tokens + EXTRACT(EPOCH FROM clock_timestamp() - b.updated_at) * :rate) >= 1
            RETURNING tokens""";

    private final JdbcClient jdbc;
    private final double capacity;
    private final double refillPerSecond;
    private final LongSupplier nanoTime;
    private final AtomicLong nextCleanup;
    private final AtomicLong nextWarning;

    DatabaseRateLimiter(JdbcClient jdbc, double capacity, double refillPerSecond, LongSupplier nanoTime) {
        this.jdbc = jdbc;
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
        this.nanoTime = nanoTime;
        long now = nanoTime.getAsLong();
        this.nextCleanup = new AtomicLong(now);
        this.nextWarning = new AtomicLong(now);
    }

    /** Gasta uma ficha. @return 0 se havia; senão, quanto esperar (ns) para a próxima */
    long take(String key) {
        long now = nanoTime.getAsLong();
        try {
            cleanup(now);
            boolean allowed = jdbc.sql(TAKE).param("key", key).param("capacity", capacity)
                    .param("rate", refillPerSecond).query(Double.class).optional().isPresent();
            return allowed ? 0 : (long) Math.ceil(NANOS_PER_SECOND / refillPerSecond);
        } catch (DataAccessException e) {
            long due = nextWarning.get();
            if (now - due >= 0 && nextWarning.compareAndSet(due, now + WARN_INTERVAL_NANOS)) {
                LOG.warn("limite de requisições indisponível (banco); requisições liberadas até voltar", e);
            }
            return 0;
        }
    }

    private void cleanup(long now) {
        long due = nextCleanup.get();
        if (now - due < 0 || !nextCleanup.compareAndSet(due, now + CLEANUP_INTERVAL_NANOS)) {
            return;
        }
        jdbc.sql("DELETE FROM rate_limit_buckets WHERE updated_at < clock_timestamp() - make_interval(secs => :full)")
                .param("full", capacity / refillPerSecond).update();
    }
}
