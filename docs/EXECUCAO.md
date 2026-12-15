# Como executar

## Requisitos

- JDK 17+. O projeto traz o Maven Wrapper, então todos usam a mesma versão do Maven (3.9.9). No Windows, troque
  `./mvnw` por `mvnw.cmd`.
- **Docker** em execução, para os testes e para o banco local.
- **PostgreSQL 16** (obrigatório): a API não sobe sem banco. Não há armazenamento em memória na aplicação.

## Local (Maven Wrapper)

```
./mvnw test                     # testes (sobem um PostgreSQL descartável com Testcontainers)
./mvnw verify                   # o que o CI roda: Checkstyle + testes + limite de cobertura (JaCoCo)
./mvnw spring-boot:test-run     # API em http://localhost:8080 com um PostgreSQL descartável (Testcontainers)
```

`spring-boot:test-run` é o jeito mais rápido de desenvolver: não precisa configurar nada, mas os dados somem ao
parar. Para dados que sobrevivem entre execuções, suba só o banco do compose e rode a API com o perfil `dev`, que já
aponta para ele:

```
docker compose up -d db
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

O esquema é criado e atualizado pelo Flyway na inicialização (`src/main/resources/db/migration`); o Hibernate só o
valida. Migração nova = arquivo `V<n>__descricao.sql` novo; nunca edite uma já aplicada.

Relatório de cobertura: `target/site/jacoco/index.html` (gerado pelo `verify`).

## Qualidade

| Verificação | Quando roda | Configuração |
|---|---|---|
| Checkstyle (linhas até 120, imports, chaves, nomes) | início de todo build | `config/checkstyle/checkstyle.xml` |
| Testes (JUnit 5, MockMvc, Testcontainers + PostgreSQL 16) | `test` | `src/test` |
| Cobertura mínima: 95% das linhas, 90% dos ramos | `verify` | `jacoco.minimum.*` no `pom.xml` |

O CI (`.github/workflows/api.yml`) roda `./mvnw verify`, publica os relatórios e constrói a imagem Docker.

## Docker Compose (API + banco)

```
docker compose up -d --build    # a API espera o healthcheck do banco
docker compose logs -f api
docker compose down             # os dados ficam no volume taskmind-db; `down -v` apaga
```

Usuário, senha, porta e perfil vêm do `.env` (modelo em `.env.example`); sem ele, valem os padrões locais do
`docker-compose.yml`. A API só responde nesta máquina (`127.0.0.1`), porque ainda não tem
autenticação. A imagem sozinha também funciona, desde que receba o banco:

```
docker build -t taskmind-api .
docker run --rm -p 127.0.0.1:8080:8080 -e DB_URL=jdbc:postgresql://host:5432/taskmind -e DB_USERNAME=taskmind -e DB_PASSWORD=... taskmind-api
```

A imagem usa o perfil `prod` por padrão. O `docker build` não roda os testes (eles precisam de Docker para o
Testcontainers); quem garante os testes é o CI.

## Variáveis de ambiente

| Variável | Padrão | Uso |
|---|---|---|
| `PORT` | `8080` | Porta HTTP |
| `SPRING_PROFILES_ACTIVE` | nenhum (`prod` na imagem Docker) | `dev` ou `prod` |
| `DB_URL` | obrigatória (`dev`: `jdbc:postgresql://localhost:5432/taskmind`) | URL JDBC do PostgreSQL |
| `DB_USERNAME` | obrigatória (`dev`: `taskmind`) | Usuário do banco |
| `DB_PASSWORD` | obrigatória (`dev`: `taskmind`; com o banco do compose, a do `.env`) | Senha do banco |
| `SPRING_FLYWAY_URL`, `SPRING_FLYWAY_USER`, `SPRING_FLYWAY_PASSWORD` | as de `DB_*` | Usuário das migrações, dono das tabelas. Em produção, use um diferente do da API: a API com um login membro de `taskmind_application` (migração `V6`), sem superusuário (como faz o compose: veja `config/postgres/app-user.sql`) |
| `DB_APP_USERNAME`, `DB_APP_PASSWORD` | `taskmind_api`; senha obrigatória no compose | Login da API no compose, criado pelo serviço `db-init` |
| `OIDC_ISSUER` | vazio (o `/api/v1` recusa todo token) | Emissor dos tokens, ex.: `http://localhost:8180/realms/taskmind` |
| `OIDC_JWK_SET_URI` | vazio (descobre pelo emissor) | Chaves públicas, quando a API alcança o provedor por outro endereço |
| `OIDC_AUDIENCE` | `taskmind-api` | Audiência exigida nos tokens |
| `LEGACY_API_ENABLED` | `true` | `false` desliga as rotas antigas (`410 Gone`) |
| `RATE_LIMIT_STORE` | `memory` (`database` no compose) | Onde ficam os baldes do limite de requisições: na instância ou no PostgreSQL (um limite só para todas as instâncias) |
| `KEYCLOAK_ADMIN_PASSWORD`, `LOGISTICS_CLIENT_SECRET` | obrigatórias no compose | Administrador do Keycloak e segredo da conta de serviço do Logistics |

`.env.example` lista as variáveis; o `.env` real fica fora do Git. O Spring não lê `.env` sozinho: exporte as
variáveis no shell ou use `docker run --env-file .env`.

## Saúde

| Caminho | Uso |
|---|---|
| `/actuator/health` | Estado geral |
| `/actuator/health/liveness` | O processo está vivo |
| `/actuator/health/readiness` | Pronto para receber tráfego: inclui a conexão com o PostgreSQL |

Em `dev`, também `/actuator/info` e `/actuator/metrics`. O `/api/health` continua existindo para o Logistics e testes
simples.

## Documentação interativa (OpenAPI)

Fora de produção: Swagger UI em `/swagger-ui.html` e o documento em `/v3/api-docs`. No perfil `prod` os dois ficam
desligados (404).

## Concorrência

Várias instâncias podem usar o mesmo banco. Edições simultâneas da mesma tarefa: a segunda recebe 409
`CONCURRENT_MODIFICATION` (versão otimista) e deve reler e tentar de novo. Operações que envolvem várias tarefas
(dependências, conclusão, reabertura, exclusão) são serializadas por um advisory lock do PostgreSQL.
