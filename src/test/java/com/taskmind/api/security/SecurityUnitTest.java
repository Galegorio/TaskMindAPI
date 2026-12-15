package com.taskmind.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Validação de token, leitura do usuário e limite de requisições, sem subir a aplicação. */
class SecurityUnitTest {

    private static final String ISSUER = "https://sso.exemplo.com/realms/taskmind";

    @AfterEach
    void limpaContexto() {
        SecurityContextHolder.clearContext();
    }

    private static Jwt token(String issuer, List<String> audience, String subject, Map<String, Object> extra) {
        Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "RS256").issuer(issuer).audience(audience)
                .issuedAt(Instant.now().minusSeconds(10)).expiresAt(Instant.now().plusSeconds(300));
        if (subject != null) {
            b.subject(subject);
        }
        extra.forEach(b::claim);
        return b.build();
    }

    @Test
    void validadorExigeEmissorAudienciaESub() {
        OAuth2TokenValidator<Jwt> v = SecurityConfig.validator(ISSUER, "taskmind-api");
        assertFalse(v.validate(token(ISSUER, List.of("taskmind-api"), "alice", Map.of())).hasErrors());
        assertTrue(v.validate(token(ISSUER, List.of("account"), "alice", Map.of())).hasErrors());
        assertTrue(v.validate(token("https://outro/realms/x", List.of("taskmind-api"), "alice", Map.of()))
                .hasErrors());
        assertTrue(v.validate(token(ISSUER, List.of("taskmind-api"), null, Map.of())).hasErrors());
        assertTrue(v.validate(token(ISSUER, List.of("taskmind-api"), "x".repeat(256), Map.of())).hasErrors());
    }

    @Test
    void semEmissorTodoTokenERecusado() {
        JwtDecoder decoder = new SecurityConfig().jwtDecoder("", "", "taskmind-api");
        assertThrows(BadJwtException.class, () -> decoder.decode("qualquer"));
        assertInstanceOf(NimbusJwtDecoder.class, new SecurityConfig().jwtDecoder(ISSUER,
                "http://keycloak:8080/realms/taskmind/protocol/openid-connect/certs", "taskmind-api"));
        // descoberta pelo emissor só no primeiro token; provedor fora do ar: token recusado, sem derrubar a API
        JwtDecoder preguicoso = new SecurityConfig().jwtDecoder("http://127.0.0.1:9/realms/x", "", "taskmind-api");
        assertInstanceOf(SecurityConfig.LazyJwtDecoder.class, preguicoso);
        assertThrows(JwtException.class, () -> preguicoso.decode("qualquer"));
        JwtDecoder recusaTudo = token -> {
            throw new BadJwtException("ruim");
        };
        assertThrows(BadJwtException.class, () -> new SecurityConfig.LazyJwtDecoder(() -> recusaTudo).decode("x"));
    }

    @Test
    void administradorDaPlataformaVemDosPapeisDoRealm() {
        Jwt admin = token(ISSUER, List.of("taskmind-api"), "root",
                Map.of("realm_access", Map.of("roles", List.of("offline_access", "taskmind-platform-admin"))));
        assertTrue(CurrentUser.from(admin, "taskmind-platform-admin").platformAdmin());
        Jwt comum = token(ISSUER, List.of("taskmind-api"), "alice", Map.of("realm_access", Map.of("roles", "x")));
        assertFalse(CurrentUser.from(comum, "taskmind-platform-admin").platformAdmin());
        Jwt semClaim = token(ISSUER, List.of("taskmind-api"), "bob", Map.of());
        assertEquals(new CurrentUser("bob", false), CurrentUser.from(semClaim, "taskmind-platform-admin"));
    }

    @Test
    void resolverSemTokenFalha() {
        CurrentUserResolver resolver = new CurrentUserResolver("taskmind-platform-admin");
        assertThrows(RuntimeException.class, () -> resolver.resolveArgument(null, null, null, null));
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(token(ISSUER, List.of("taskmind-api"), "alice", Map.of())));
        assertEquals("alice", resolver.resolveArgument(null, null, null, null).subject());
    }

    @Test
    void baldeEsvaziaEEncheComOTempo() throws Exception {
        AtomicLong agora = new AtomicLong();
        RateLimitFilter filter = new RateLimitFilter(true, 2, 1.0, agora::get);
        assertEquals(200, call(filter, "/api/tasks", "10.0.0.1").getStatus());
        assertEquals(200, call(filter, "/api/tasks", "10.0.0.1").getStatus());
        MockHttpServletResponse barrada = call(filter, "/api/tasks", "10.0.0.1");
        assertEquals(429, barrada.getStatus());
        assertEquals("1", barrada.getHeader("Retry-After"));
        assertTrue(barrada.getContentAsString().contains("RATE_LIMITED"));
        assertEquals(200, call(filter, "/api/tasks", "10.0.0.2").getStatus()); // outro cliente, outro balde
        assertEquals(200, call(filter, "/actuator/health", "10.0.0.1").getStatus()); // fora de /api
        agora.addAndGet(1_000_000_000L);
        assertEquals(200, call(filter, "/api/tasks", "10.0.0.1").getStatus());
    }

    @Test
    void usuarioAutenticadoTemBaldeProprio() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 1, 1.0, () -> 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(token(ISSUER, List.of("taskmind-api"), "alice", Map.of()), List.of()));
        assertEquals(200, call(filter, "/api/v1/me", "10.0.0.1").getStatus());
        assertEquals(429, call(filter, "/api/v1/me", "10.0.0.1").getStatus());
        SecurityContextHolder.clearContext();
        assertEquals(200, call(filter, "/api/v1/me", "10.0.0.1").getStatus()); // o IP tem balde separado
    }

    @Test
    void desligadoNaoLimitaEClientesInativosSaoDescartados() throws Exception {
        RateLimitFilter off = new RateLimitFilter(false, 1, 1.0, () -> 0L);
        for (int i = 0; i < 5; i++) {
            assertEquals(200, call(off, "/api/tasks", "10.0.0.1").getStatus());
        }
        AtomicLong agora = new AtomicLong();
        RateLimitFilter filter = new RateLimitFilter(true, 1, 1.0, agora::get);
        for (int i = 0; i < RateLimitFilter.MAX_TRACKED_CLIENTS; i++) {
            filter.take("c" + i);
        }
        agora.addAndGet(5_000_000_000L); // todos os baldes encheram de novo
        filter.take("novo");
        assertEquals(1, filter.trackedClients());
        assertThrows(IllegalArgumentException.class, () -> new RateLimitFilter(true, 0, 1.0, () -> 0L));
        assertThrows(IllegalArgumentException.class, () -> new RateLimitFilter(true, 1, 0.0, () -> 0L));
        assertThrows(IllegalArgumentException.class, () -> new RateLimitFilter(true, 1, Double.NaN, () -> 0L));
    }

    private static MockHttpServletResponse call(RateLimitFilter filter, String path, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
