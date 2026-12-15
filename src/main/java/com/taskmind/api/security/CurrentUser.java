package com.taskmind.api.security;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Quem faz a requisição no {@code /api/v1}, lido do token já validado.
 *
 * @param subject       {@code sub} do token: o id estável do usuário ou da conta de serviço no provedor de identidade
 * @param platformAdmin tem o papel de administrador da plataforma (vale em todas as organizações)
 */
public record CurrentUser(String subject, boolean platformAdmin) {

    /** Tamanho máximo do {@code sub} aceito (é a coluna {@code subject} dos vínculos). */
    public static final int MAX_SUBJECT_LENGTH = 255;

    public CurrentUser {
        Objects.requireNonNull(subject, "subject");
    }

    /**
     * @param platformAdminRole papel de realm (Keycloak: {@code realm_access.roles}) que torna o usuário
     *                          administrador da plataforma
     */
    static CurrentUser from(Jwt jwt, String platformAdminRole) {
        String subject = Objects.requireNonNull(jwt.getSubject(), "o token não tem sub");
        return new CurrentUser(subject, realmRoles(jwt).contains(platformAdminRole));
    }

    private static Collection<?> realmRoles(Jwt jwt) {
        Object realmAccess = jwt.getClaims().get("realm_access");
        if (realmAccess instanceof Map<?, ?> map && map.get("roles") instanceof Collection<?> roles) {
            return roles;
        }
        return List.of();
    }
}
