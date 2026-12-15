package com.taskmind.api.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Metadados do documento OpenAPI ({@code /v3/api-docs}) e da Swagger UI ({@code /swagger-ui.html}). Os dois ficam
 * ligados por padrão e em {@code dev}, e desligados em {@code prod} ({@code application-prod.properties}).
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    /**
     * @param build informações do build ({@code META-INF/build-info.properties}, gerado pelo Maven); ausentes quando
     *              a aplicação roda sem passar pelo Maven (ex.: direto pela IDE), e então a versão aparece como "dev"
     */
    @Bean
    OpenAPI taskMindOpenApi(ObjectProvider<BuildProperties> build) {
        BuildProperties props = build.getIfAvailable();
        String version = props != null ? props.getVersion() : "dev";
        return new OpenAPI().info(new Info()
                .title("TaskMind API")
                .version(version)
                .description("Tarefas com ciclo de vida, dependências e priorização por estratégias. "
                        + "Todo erro sai como JSON com error, code e message.")
                .license(new License().name("MIT").url("https://opensource.org/licenses/MIT")))
                // /api/v1: token de acesso (JWT) do provedor de identidade, no cabeçalho Authorization
                .components(new Components().addSecuritySchemes("bearer", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
}
