# Segurança — TaskMind API

## Como relatar uma vulnerabilidade

Não abra uma issue pública. Use **Security → Report a vulnerability** neste repositório (relato privado do GitHub). Descreva o endpoint ou componente, os passos para reproduzir e o impacto esperado. A resposta inicial vem em até 7 dias; a correção é publicada no `develop` e depois no `main`, e o relato é creditado se você quiser.

Versões atendidas: somente a última versão do `main`.

## Estado atual

O **`/api/v1`** exige token OAuth2/OIDC (Keycloak) e separa os dados por organização, com papéis. As **rotas
antigas** (`/api/...`) continuam sem autenticação, numa organização à parte ("legacy"), e são obsoletas. Até
desligá-las (`LEGACY_API_ENABLED=false`, que as faz responder `410`):

- não exponha a porta da API fora de uma rede confiável; o `docker-compose.yml` a publica só em `127.0.0.1`;
- ou bloqueie `/api/` (exceto `/api/v1/`) no proxy.

## Controles em vigor

| Área | Controle |
|---|---|
| Autenticação (`/api/v1`) | JWT validado pela assinatura (JWKS do provedor), emissor, validade, audiência (`taskmind-api`) e `sub`. Sem provedor configurado, todo token é recusado (o v1 fica fechado, não aberto). Sem sessão nem cookie. |
| Autorização (`/api/v1`) | Papéis por organização (OWNER, ADMIN, MANAGER, MEMBER, COURIER, VIEWER) checados no serviço. Quem não participa recebe 404, sem revelar se a organização existe. A organização nunca fica sem dono. |
| Multi-tenant | Toda consulta e escrita de tarefas é filtrada pela organização em vigor; fora de um escopo, o repositório falha (não devolve dados de todas). O lock do grafo é por organização. Um id interno pertence a uma única organização para sempre. |
| Row-Level Security | Segunda barreira, no PostgreSQL (migração `V4`): com uma organização em vigor, a conexão assume o papel `taskmind_tenant` (sem posse das tabelas) e `taskmind.organization`; as políticas de `tasks`, `task_history`, `task_identities` e `task_dependencies` escondem as linhas das outras organizações e recusam escrita com a organização errada, mesmo numa consulta que esqueça o filtro. A troca é conferida antes de cada comando, e a conexão volta ao usuário de login ao sair do escopo (não leva a organização de volta ao pool). |
| Identificadores (`/api/v1`) | UUID gerado pelo servidor; o id interno não sai nem em mensagens de erro. O histórico guarda o autor (`sub`) e continua ligado à identidade e à organização originais depois da exclusão. |
| Usuários do banco | No compose, a API se conecta com um login próprio (`DB_APP_USERNAME`), membro de `taskmind_application` (migração `V6`): lê e escreve dados, mas não é superusuário, não cria papéis nem tabelas e não é dona de nenhuma, de modo que as políticas de RLS valem também fora de uma organização (nenhuma tarefa aparece). As migrações rodam com o dono das tabelas (`SPRING_FLYWAY_*`). O serviço `db-init` cria o login e atualiza a senha a cada `up`. |
| Limites | 120 requisições de rajada e 20/s por cliente (`429` com `Retry-After`), por instância (`RATE_LIMIT_STORE=memory`) ou no PostgreSQL para todas as instâncias juntas (`database`, padrão no `docker-compose.yml`; se o banco falhar, a requisição passa e o erro vai ao log); cotas de organizações por usuário, membros e tarefas por organização; paginação obrigatória (máximo 200) no v1. |
| Concorrência (`/api/v1`) | `If-Match` obrigatório em alterações (`428` sem ele, `412` com versão velha). |
| Entrada | Corpo limitado a 1 MiB (4 MiB em `/api/prioritization/rank`), inclusive em envio *chunked*: acima disso, `413`. Validação de tamanho e formato dos campos; JSON com campos desconhecidos é recusado. |
| Concorrência | `ETag`/`If-Match` e versão otimista (`@Version`) contra atualização perdida; *advisory lock* do PostgreSQL nas operações que precisam ser serializadas. |
| Erros e logs | Respostas de erro não trazem stack trace, SQL nem valores enviados. Violação de restrição do banco é registrada só com o nome da restrição e o SQLState. |
| Actuator | Só `health` exposto em produção, sem detalhes (`show-details=never`). |
| Contêiner | Usuário sem root (UID 10001), `no-new-privileges`, todas as *capabilities* removidas, sistema de arquivos somente leitura (exceto `/tmp`), *healthcheck* pelo grupo `readiness`. A imagem aplica as correções de segurança do sistema publicadas depois da imagem base. |
| CI (`api.yml`) | Checkstyle, SpotBugs, testes com cobertura mínima (95% linhas, 90% ramos); varredura da imagem com Trivy (falha em HIGH/CRITICAL com correção disponível) e SBOM CycloneDX publicado como artefato. |
| CI (`security.yml`) | Gitleaks no histórico inteiro, CodeQL (`security-extended`) para Java e para os workflows, Trivy no `pom.xml` e no `Dockerfile`. Roda a cada push e toda segunda-feira. |
| Cadeia de suprimentos | Actions fixadas por SHA de commit; Gitleaks e Trivy baixados da release oficial e conferidos por SHA-256; Dependabot para Maven, Actions e imagens Docker. |

## Limitações conhecidas

1. Rotas antigas sem autenticação, enquanto não forem desligadas.
2. Com `RATE_LIMIT_STORE=memory` (padrão fora do compose), o limite é por instância.
3. Ainda não há workspaces dentro da organização.
4. As migrações `V4` e `V6` criam papéis, o que exige `CREATEROLE` do usuário das migrações. Fora do compose, crie
   o login da API como em `config/postgres/app-user.sql`; com o mesmo usuário para API e migrações, a API volta a
   ser dona das tabelas e o RLS só vale dentro das organizações.
5. O Keycloak do `docker-compose.yml` roda em modo de desenvolvimento (banco embutido, HTTP): em produção, use um
   Keycloak com banco próprio e HTTPS.

## Próximos passos

1. Desligar as rotas antigas depois da migração dos clientes (data em `taskmind.legacy-api.sunset`, 30/06/2027;
   antes disso, `LEGACY_API_ENABLED=false` já as desliga).
2. Workspaces dentro da organização.
3. Senhas do banco num cofre (Docker secrets, Vault) em vez do `.env`.
