package com.taskmind.api.web;

import com.taskmind.api.tenancy.TenantContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rotas antigas ({@code /api/...}, fora do {@code /api/v1}): sem autenticação, todas na organização legada.
 *
 * <ul>
 *   <li>a requisição roda no escopo de {@link TenantContext#LEGACY_ORGANIZATION};
 *   <li>a resposta avisa que a rota é obsoleta: {@code Deprecation}, {@code Sunset} (data de desligamento,
 *       {@code taskmind.legacy-api.sunset}) e {@code Link} para a versão sucessora (RFC 9745 e RFC 8594);
 *   <li>com {@code taskmind.legacy-api.enabled=false}, respondem {@code 410 Gone}: é o desligamento.
 * </ul>
 */
@Component
public class LegacyApiFilter extends OncePerRequestFilter {

    static final String LEGACY_PREFIX = "/api/";
    static final String V1_PREFIX = "/api/v1/";
    /** Sonda sem dados de organização: continua respondendo depois do desligamento das rotas antigas. */
    static final String HEALTH_PATH = "/api/health";

    private final boolean enabled;
    private final String sunset;

    public LegacyApiFilter(@Value("${taskmind.legacy-api.enabled:true}") boolean enabled,
            @Value("${taskmind.legacy-api.sunset:2027-06-30}") LocalDate sunset) {
        this.enabled = enabled;
        this.sunset = DateTimeFormatter.RFC_1123_DATE_TIME.format(sunset.atStartOfDay(ZoneOffset.UTC));
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith(LEGACY_PREFIX) || path.startsWith(V1_PREFIX) || "/api/v1".equals(path)
                || HEALTH_PATH.equals(path);
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        response.setHeader("Deprecation", "true");
        response.setHeader("Sunset", sunset);
        response.setHeader("Link", "</api/v1>; rel=\"successor-version\"");
        if (!enabled) {
            response.setStatus(HttpStatus.GONE.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"error\":\"Gone\",\"code\":\"LEGACY_API_DISABLED\","
                    + "\"message\":\"As rotas /api foram desligadas: use /api/v1.\"}");
            return;
        }
        try (TenantContext.Scope scope = TenantContext.open(TenantContext.LEGACY_ORGANIZATION, null)) {
            chain.doFilter(request, response);
        }
    }
}
