package com.taskmind.api.security;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Permite declarar {@link CurrentUser} como parâmetro de um método de controller do {@code /api/v1}. */
@Configuration(proxyBeanMethods = false)
public class CurrentUserResolver implements HandlerMethodArgumentResolver, WebMvcConfigurer {

    private final String platformAdminRole;

    /** @param platformAdminRole papel de realm que dá acesso de administrador a todas as organizações */
    public CurrentUserResolver(
            @Value("${taskmind.security.platform-admin-role:taskmind-platform-admin}") String platformAdminRole) {
        this.platformAdminRole = platformAdminRole;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(this);
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == CurrentUser.class;
    }

    /** @throws AuthenticationCredentialsNotFoundException sem token validado (vira 401) */
    @Override
    public CurrentUser resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) {
            throw new AuthenticationCredentialsNotFoundException("requisição sem token validado");
        }
        return CurrentUser.from(jwt, platformAdminRole);
    }
}
