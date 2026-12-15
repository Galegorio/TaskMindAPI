package com.taskmind.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.taskmind.api.support.IntegrationTest;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Limite de requisições no PostgreSQL: duas "instâncias" dividem o mesmo balde. */
@IntegrationTest
class DatabaseRateLimiterTest {

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void limpa() {
        jdbc.sql("TRUNCATE rate_limit_buckets").update();
    }

    @Test
    void instanciasDividemOBalde() {
        DatabaseRateLimiter a = new DatabaseRateLimiter(jdbc, 3, 0.001, () -> 0L);
        DatabaseRateLimiter b = new DatabaseRateLimiter(jdbc, 3, 0.001, () -> 0L);
        assertEquals(0, a.take("sub:ana"));
        assertEquals(0, b.take("sub:ana"));
        assertEquals(0, a.take("sub:ana"));
        assertTrue(b.take("sub:ana") > 0); // as três fichas já foram, somando as duas instâncias
        assertEquals(0, b.take("sub:bia")); // outro cliente, outro balde
    }

    @Test
    void baldeReabasteceComOTempoDoBanco() {
        DatabaseRateLimiter limiter = new DatabaseRateLimiter(jdbc, 1, 1000, () -> 0L);
        assertEquals(0, limiter.take("ip:1"));
        jdbc.sql("UPDATE rate_limit_buckets SET updated_at = updated_at - interval '1 second'").update();
        assertEquals(0, limiter.take("ip:1"));
    }

    @Test
    void limpezaApagaBaldesParadosEFalhaDoBancoLiberaARequisicao() {
        AtomicLong agora = new AtomicLong();
        DatabaseRateLimiter limiter = new DatabaseRateLimiter(jdbc, 1, 1, agora::get);
        limiter.take("ip:velho");
        jdbc.sql("UPDATE rate_limit_buckets SET updated_at = updated_at - interval '1 hour'").update();
        agora.addAndGet(DatabaseRateLimiter.CLEANUP_INTERVAL_NANOS);
        limiter.take("ip:novo");
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM rate_limit_buckets").query(Long.class).single());

        DatabaseRateLimiter semTabela = new DatabaseRateLimiter(
                JdbcClient.create(new org.springframework.jdbc.datasource.SimpleDriverDataSource()), 1, 1, () -> 0L);
        assertEquals(0, semTabela.take("ip:1"));
        assertEquals(0, semTabela.take("ip:1"));
    }
}
