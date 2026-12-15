# Segurança — TaskMind API

## Como relatar uma vulnerabilidade

Não abra uma issue pública. Use **Security → Report a vulnerability** neste repositório (relato privado do GitHub). Descreva o endpoint ou componente, os passos para reproduzir e o impacto esperado. A resposta inicial vem em até 7 dias; a correção é publicada no `develop` e depois no `main`, e o relato é creditado se você quiser.

Versões atendidas: somente a última versão do `main`.

## Estado atual: leia antes de expor a API

**A API ainda não tem autenticação nem autorização.** Qualquer cliente que alcance a porta lê e altera todas as tarefas. Até a versão `/api/v1` (abaixo) ficar pronta:

- rode a API só em rede confiável; o `docker-compose.yml` publica a porta apenas em `127.0.0.1`;
- não a coloque atrás de um proxy público sem autenticação no proxy;
- troque `DB_PASSWORD` no `.env`: o padrão `taskmind` serve só para desenvolvimento local.

## Controles em vigor

| Área | Controle |
|---|---|
| Entrada | Corpo limitado a 1 MiB (4 MiB em `/api/prioritization/rank`), inclusive em envio *chunked*: acima disso, `413`. Validação de tamanho e formato dos campos; JSON com campos desconhecidos é recusado. |
| Concorrência | `ETag`/`If-Match` e versão otimista (`@Version`) contra atualização perdida; *advisory lock* do PostgreSQL nas operações que precisam ser serializadas. |
| Erros e logs | Respostas de erro não trazem stack trace, SQL nem valores enviados. Violação de restrição do banco é registrada só com o nome da restrição e o SQLState. |
| Actuator | Só `health` exposto em produção, sem detalhes (`show-details=never`). |
| Contêiner | Usuário sem root (UID 10001), `no-new-privileges`, todas as *capabilities* removidas, sistema de arquivos somente leitura (exceto `/tmp`), *healthcheck* pelo grupo `readiness`. A imagem aplica as correções de segurança do sistema publicadas depois da imagem base. |
| CI (`api.yml`) | Checkstyle, SpotBugs, testes com cobertura mínima (95% linhas, 90% ramos); varredura da imagem com Trivy (falha em HIGH/CRITICAL com correção disponível) e SBOM CycloneDX publicado como artefato. |
| CI (`security.yml`) | Gitleaks no histórico inteiro, CodeQL (`security-extended`) para Java e para os workflows, Trivy no `pom.xml` e no `Dockerfile`. Roda a cada push e toda segunda-feira. |
| Cadeia de suprimentos | Actions fixadas por SHA de commit; Gitleaks e Trivy baixados da release oficial e conferidos por SHA-256; Dependabot para Maven, Actions e imagens Docker. |

## Limitações conhecidas

1. Sem autenticação, autorização nem separação por organização (todos os dados são de todos).
2. Sem limite de requisições por cliente (*rate limiting*).
3. Paginação opcional: listagens sem `page`/`size` devolvem tudo.
4. `If-Match` opcional: um `PATCH`/`DELETE` sem ele sobrescreve sem conferir a versão.
5. A auditoria não registra quem fez a mudança, porque ainda não há usuário.
6. O id da tarefa é um inteiro escolhido pelo cliente: previsível, fácil de enumerar e sujeito a colisão entre clientes.

## Plano: `/api/v1`

As mudanças que quebram contrato entram numa versão nova, `/api/v1`. As rotas atuais em `/api` continuam funcionando, marcadas como obsoletas (`Deprecation`/`Sunset`), até os clientes migrarem.

1. **Identidade**: OAuth2/OIDC com Keycloak; a API valida JWT como *resource server*. Integração entre serviços (Logistics) por *client credentials* com escopos próprios.
2. **Autorização**: papéis Platform Admin, Owner, Admin, Manager, Member, Courier e Viewer, checados no serviço, não só na rota.
3. **Multi-tenant**: Organization, Workspace, User e Membership. Toda consulta, chave de idempotência, lock e registro de auditoria leva a organização; avaliar *Row-Level Security* do PostgreSQL como segunda barreira.
4. **Identificadores**: UUID gerado pelo servidor, mais `externalId` do cliente; o histórico fica ligado à identidade original e à organização.
5. **Operações**: `If-Match` obrigatório em alterações (`428` sem ele, `412` com versão velha); auditoria com o autor.
6. **Recursos**: paginação obrigatória (padrão 50, máximo 200), *rate limiting* por cliente e cotas por organização.
7. **Infraestrutura**: `DB_PASSWORD` obrigatório no compose, sem valor padrão.
