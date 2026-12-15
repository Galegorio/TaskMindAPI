package com.taskmind.api.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * Autenticação do {@code /api/v1}: OAuth2/OIDC, com JWT emitido pelo provedor de identidade (Keycloak). A API só
 * valida tokens (resource server); não guarda senha nem sessão.
 *
 * <ul>
 *   <li>{@code /api/v1/**} exige token válido: assinatura (chaves do JWKS do provedor), emissor, audiência
 *       ({@code taskmind.security.jwt.audience}), validade e {@code sub}. Sem token ou com token inválido: 401;
 *   <li>a autorização (papel na organização) é do serviço, não da rota: veja {@code OrganizationService};
 *   <li>as rotas antigas ({@code /api/...}) seguem abertas enquanto não forem desligadas
 *       ({@code taskmind.legacy-api.enabled}); Actuator e documentação também não pedem token.
 * </ul>
 *
 * <p>Sem provedor configurado ({@code taskmind.security.jwt.issuer} vazio), a aplicação sobe, mas todo token é
 * recusado: o {@code /api/v1} fica inacessível em vez de aberto.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, ex) -> writeError(response,
                HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "token de acesso ausente, inválido ou expirado");
        AccessDeniedHandler forbidden = (request, response, ex) -> writeError(response, HttpStatus.FORBIDDEN,
                "FORBIDDEN", "sem permissão para esta operação");
        http
                // API sem sessão nem cookie: o token vai em cada requisição, então não há CSRF a proteger
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .requestCache(c -> c.disable())
                .anonymous(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1", "/api/v1/**").authenticated()
                        .anyRequest().permitAll())
                .oauth2ResourceServer(o -> o
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden));
        return http.build();
    }

    /**
     * Decodificador e validador dos tokens.
     *
     * @param issuer    emissor esperado ({@code iss}), ex.: {@code https://sso.exemplo.com/realms/taskmind}
     * @param jwkSetUri onde buscar as chaves públicas; vazio = descobre pelo emissor. Útil quando a API alcança o
     *                  provedor por outro endereço (rede interna) que não o do {@code iss}
     * @param audience  audiência exigida ({@code aud}): o token tem de ter sido emitido para esta API
     */
    @Bean
    JwtDecoder jwtDecoder(@Value("${taskmind.security.jwt.issuer:}") String issuer,
            @Value("${taskmind.security.jwt.jwk-set-uri:}") String jwkSetUri,
            @Value("${taskmind.security.jwt.audience:taskmind-api}") String audience) {
        if (issuer.isBlank()) {
            log.warn("taskmind.security.jwt.issuer não configurado: o /api/v1 recusará todo token");
            return token -> {
                throw new BadJwtException("provedor de identidade não configurado");
            };
        }
        OAuth2TokenValidator<Jwt> validator = validator(issuer, audience);
        if (jwkSetUri.isBlank()) {
            // a descoberta pelo emissor consulta o provedor: fica para o primeiro token, para a API subir mesmo
            // com o provedor fora do ar (até lá, os tokens são recusados)
            return new LazyJwtDecoder(() -> withValidator(NimbusJwtDecoder.withIssuerLocation(issuer).build(),
                    validator));
        }
        return withValidator(NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build(), validator);
    }

    private static NimbusJwtDecoder withValidator(NimbusJwtDecoder decoder, OAuth2TokenValidator<Jwt> validator) {
        decoder.setJwtValidator(validator);
        return decoder;
    }

    /** Cria o decodificador no primeiro uso; se a criação falhar, o token é recusado e a próxima tentativa refaz. */
    static final class LazyJwtDecoder implements JwtDecoder {
        private final Supplier<JwtDecoder> factory;
        private volatile JwtDecoder delegate;

        LazyJwtDecoder(Supplier<JwtDecoder> factory) {
            this.factory = factory;
        }

        @Override
        public Jwt decode(String token) {
            JwtDecoder current = delegate;
            if (current == null) {
                synchronized (this) {
                    if (delegate == null) {
                        try {
                            delegate = factory.get();
                        } catch (RuntimeException e) {
                            log.warn("provedor de identidade indisponível: {}", e.getMessage());
                            throw new JwtException("provedor de identidade indisponível", e);
                        }
                    }
                    current = delegate;
                }
            }
            return current.decode(token);
        }
    }

    /** Validade e emissor (padrão do Spring), mais audiência e {@code sub} presentes. */
    static OAuth2TokenValidator<Jwt> validator(String issuer, String audience) {
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(JwtValidators.createDefaultWithIssuer(issuer));
        validators.add(jwt -> {
            List<String> aud = jwt.getAudience();
            return aud != null && aud.contains(audience) ? OAuth2TokenValidatorResult.success()
                    : failure("o token não foi emitido para esta API (aud)");
        });
        validators.add(jwt -> {
            String sub = jwt.getSubject();
            return sub != null && !sub.isBlank() && sub.length() <= CurrentUser.MAX_SUBJECT_LENGTH
                    ? OAuth2TokenValidatorResult.success()
                    : failure("o token não identifica o usuário (sub)");
        });
        return new DelegatingOAuth2TokenValidator<>(validators);
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }

    /** Mesmo formato de erro do resto da API ({@code error}, {@code code}, {@code message}). */
    static void writeError(HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        if (status == HttpStatus.UNAUTHORIZED) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        String error = status == HttpStatus.UNAUTHORIZED ? "Unauthorized" : "Forbidden";
        response.getWriter().write("{\"error\":\"" + error + "\",\"code\":\"" + code + "\",\"message\":\""
                + message + "\"}");
    }
}
