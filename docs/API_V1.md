# Referência da API v1

Base: `http://localhost:8080/api/v1`. Mesmas regras de tarefas da [API antiga](API.md) (estados, dependências, filas,
formato de erro), com **autenticação**, **organizações** e um contrato mais estrito. As rotas antigas (`/api/...`)
continuam funcionando, sem autenticação e numa organização à parte ("legacy"), mas são obsoletas: respondem com
`Deprecation: true`, `Sunset` (data prevista de desligamento) e `Link` para esta versão. Com
`LEGACY_API_ENABLED=false`, passam a responder `410 Gone`.

## Autenticação

Toda rota do v1 exige um token de acesso (JWT) do provedor de identidade (Keycloak) no cabeçalho
`Authorization: Bearer <token>`. A API confere assinatura, emissor (`OIDC_ISSUER`), validade, audiência
(`taskmind-api`) e `sub`. Sem token ou com token inválido: `401` com `{"code":"UNAUTHENTICATED"}`.

No `docker compose`, o Keycloak sobe em `http://localhost:8180` com o realm `taskmind`:

| Cliente | Uso |
|---|---|
| `taskmind-web` | Pessoas: authorization code com PKCE (navegador ou CLI) |
| `taskmind-logistics` | Conta de serviço do Logistics: client credentials, segredo em `LOGISTICS_CLIENT_SECRET` |

Usuários são criados no console (`http://localhost:8180/admin`, usuário `admin`, senha `KEYCLOAK_ADMIN_PASSWORD`).
O papel de realm `taskmind-platform-admin` torna o usuário administrador de todas as organizações.
Tokens do `taskmind-web` também levam a audiência `taskmind-logistics`, para usar a API REST do TaskMind
Logistics; lá, alterar dados exige o papel de realm `logistics-operator` (atribua no console).

```bash
# token da conta de serviço do Logistics (o "sub" dela é o usuário da conta de serviço)
TOKEN=$(curl -s http://localhost:8180/realms/taskmind/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=taskmind-logistics -d client_secret="$LOGISTICS_CLIENT_SECRET" \
  | jq -r .access_token)
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/me
```

## Organizações e papéis

Toda tarefa pertence a uma organização. Quem cria a organização vira `OWNER`. Para incluir alguém, use o `sub` dele
no provedor de identidade.

| Papel | Ler tarefas | Mudar estado | Criar e editar | Excluir tarefas | Ver membros | Gerir membros | Renomear e excluir a organização |
|---|---|---|---|---|---|---|---|
| `OWNER` | sim | sim | sim | sim | sim | todos | sim |
| `ADMIN` | sim | sim | sim | sim | sim | abaixo de `ADMIN` | não |
| `MANAGER` | sim | sim | sim | sim | sim | não | não |
| `MEMBER` | sim | sim | sim | não | não | não | não |
| `COURIER` | sim | sim | não | não | não | não | não |
| `VIEWER` | sim | não | não | não | não | não | não |

- Quem não participa da organização recebe `404 ORGANIZATION_NOT_FOUND`, exista ela ou não.
- Participante sem a permissão: `403 FORBIDDEN`, com `permission` (ex.: `TASK_DELETE`).
- A organização nunca fica sem dono: rebaixar ou remover o último `OWNER` dá `409 LAST_OWNER`.
- Qualquer membro pode sair (remover a si mesmo).

| Método | Caminho | Descrição | Sucesso |
|---|---|---|---|
| GET | `/me` | Quem está autenticado | 200 `{"subject":"...","platformAdmin":false}` |
| GET | `/organizations` | Organizações de que você participa, com o seu papel | 200 (página) |
| POST | `/organizations` | Cria (`{"slug":"acme","name":"Acme"}`); você vira `OWNER` | 201 |
| GET | `/organizations/{org}` | Consulta | 200 |
| PATCH | `/organizations/{org}` | Renomeia (`{"name":"..."}`) | 200 |
| DELETE | `/organizations/{org}` | Exclui, se não tiver tarefas (senão `409 ORGANIZATION_NOT_EMPTY`) | 204 |
| GET | `/organizations/{org}/members` | Membros | 200 (página) |
| PUT | `/organizations/{org}/members/{sub}` | Inclui (201) ou muda o papel (200): `{"role":"MEMBER"}` | 201 / 200 |
| DELETE | `/organizations/{org}/members/{sub}` | Remove | 204 |

## Tarefas

Caminhos relativos a `/organizations/{org}`.

| Método | Caminho | Descrição | Sucesso |
|---|---|---|---|
| POST | `/tasks` | Cria (`externalId` opcional, `title`, `priority`, `description`, `dueAt`) | 201 com `ETag` |
| GET | `/tasks` | Página das tarefas; filtros `status`, `priority`, `dueBefore`, `externalId` | 200 (página) |
| GET | `/tasks/{id}` | Consulta | 200 com `ETag` |
| PATCH | `/tasks/{id}` | Altera título, prioridade, descrição e/ou prazo. **Exige `If-Match`** | 200 com `ETag` |
| DELETE | `/tasks/{id}` | Exclui (409 se outras dependem dela). **Exige `If-Match`** | 204 |
| PATCH | `/tasks/{id}/status` | Muda o estado. **Exige `If-Match`** | 200 com `ETag` |
| GET | `/tasks/{id}/history` | Histórico com o autor de cada mudança (`actor`); vale depois da exclusão | 200 |
| GET | `/tasks/{id}/dependencies` | Dependências e bloqueio | 200 |
| POST | `/tasks/{id}/dependencies` | Passa a depender de outra tarefa da organização (`{"dependsOn":"<uuid>"}`) | 201 |
| DELETE | `/tasks/{id}/dependencies/{dependsOn}` | Remove a dependência | 204 |
| GET | `/queues/pending` | Fila de trabalho (`strategy`, `now`, `urgentWindowMinutes`) | 200 (página de UUIDs) |
| GET | `/queues/urgent` | Pendentes na janela de urgência | 200 (página de UUIDs) |
| GET | `/queues/overdue` | Abertas com prazo vencido | 200 (página de UUIDs) |

`POST /api/v1/prioritization/rank` funciona como na API antiga, exigindo token.

### O que muda em relação às rotas antigas

- **Identificador**: `id` é um UUID gerado pelo servidor. O id do seu sistema vai em `externalId` (até 100
  caracteres, único na organização; repetido dá `409 DUPLICATE_EXTERNAL_ID`). Enviar `id` no corpo dá 400.
- **Sem `completed`**: use `status`. A tarefa nasce `PENDING`.
- **Paginação obrigatória**: listagens e filas vêm num envelope `{"items":[...],"page":0,"size":50,"total":123}`.
  Padrão 50, máximo 200 (`page` a partir de 0).
- **`If-Match` obrigatório** em `PATCH`, `DELETE` e `/status`, com o `ETag` do último GET: sem ele (ou com `*`),
  `428 PRECONDITION_REQUIRED`; com uma versão velha, `412 TASK_CHANGED`. Assim duas pessoas não sobrescrevem a
  edição uma da outra.
- **Erros com UUIDs**: `taskId`, `dependencyId`, `cycle` e `dependents` trazem os UUIDs; o id interno nunca aparece.
- **Histórico com autor**: cada entrada traz `actor` (o `sub` de quem fez).

## Limites

| Limite | Padrão | Ao passar |
|---|---|---|
| Requisições por cliente (usuário do token ou IP); por instância ou, com `RATE_LIMIT_STORE=database`, somando todas | 120 de rajada, 20 por segundo | `429 RATE_LIMITED` com `Retry-After` |
| Organizações criadas por usuário | 10 | `409 QUOTA_EXCEEDED` |
| Membros por organização | 1000 | `409 QUOTA_EXCEEDED` |
| Tarefas por organização | 100.000 | `409 QUOTA_EXCEEDED` |
| Corpo da requisição | 1 MB (4 MB no ranking) | `413 PAYLOAD_TOO_LARGE` |

Configuráveis em `taskmind.rate-limit.*` e `taskmind.quotas.*` (`application.properties`).
