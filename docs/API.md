# Referência da API

> **Obsoleta.** Estas rotas (`/api/...`) não têm autenticação e serão desligadas (cabeçalho `Sunset`). Use a
> [API v1](API_V1.md): autenticação, organizações, UUIDs, paginação e `If-Match` obrigatórios.

Base: `http://localhost:8080/api`. Corpo e respostas em JSON. Os dados ficam no PostgreSQL. Saúde para orquestradores: `/actuator/health/liveness` e
`/actuator/health/readiness` (ver `EXECUCAO.md`). Fora de produção, a documentação interativa fica em
`/swagger-ui.html` (OpenAPI em `/v3/api-docs`).

| Método | Caminho | Descrição | Sucesso |
|---|---|---|---|
| GET | `/health` | Verifica se a API responde | 200 `{"status":"ok"}` |
| POST | `/tasks` | Cadastra uma tarefa | 201 com a tarefa |
| GET | `/tasks` | Lista as tarefas na ordem de cadastro; aceita filtros e paginação | 200 |
| GET | `/tasks/{id}` | Consulta uma tarefa | 200 |
| PATCH | `/tasks/{id}` | Altera título, prioridade, descrição e/ou prazo | 200 com a tarefa |
| DELETE | `/tasks/{id}` | Exclui a tarefa (409 se outras dependem dela) | 204 |
| PATCH | `/tasks/{id}/status` | Muda o estado da tarefa | 200 com a tarefa |
| GET | `/tasks/{id}/history` | Histórico da tarefa, disponível mesmo depois da exclusão | 200 |
| GET | `/tasks/pending` | IDs das pendentes; padrão: prioridade decrescente | 200 `[102,104,101,105]` |
| GET | `/tasks/urgent` | IDs das pendentes com prazo na janela de urgência (inclui atrasadas) | 200 |
| GET | `/tasks/overdue` | IDs das abertas com prazo vencido, do prazo mais antigo ao mais recente | 200 |
| GET | `/tasks/{id}/dependencies` | Dependências da tarefa e se ela está bloqueada | 200 |
| POST | `/tasks/{id}/dependencies` | A tarefa passa a depender de outra | 201 |
| DELETE | `/tasks/{id}/dependencies/{dependencyId}` | Remove a dependência | 204 |
| POST | `/prioritization/rank` | Ordena uma coleção enviada, sem gravar nada | 200 |

## POST /tasks

```json
{"id": 101, "title": "Estudar Python", "priority": 3, "completed": false,
 "description": "capítulos 1 a 3", "dueAt": "2026-12-05T18:00:00Z"}
```

- `id`: obrigatório, inteiro, único.
- `title`: obrigatório, não vazio, até 200 caracteres.
- `priority`: obrigatório, inteiro de 1 a 5.
- `completed`: opcional, padrão `false` (obsoleto: prefira criar e depois mudar o `status`).
- `description`: opcional, até 2000 caracteres.
- `dueAt`: opcional, prazo em ISO-8601 (ex.: `2026-12-05T18:00:00Z`).

Resposta (a mesma de `GET /tasks`, `GET /tasks/{id}`, `PATCH`):

```json
{"id": 101, "title": "Estudar Python", "priority": 3, "completed": false, "status": "PENDING", "blocked": false,
 "description": "capítulos 1 a 3", "createdAt": "2026-12-02T12:00:00Z", "updatedAt": "2026-12-02T12:00:00Z",
 "dueAt": "2026-12-05T18:00:00Z", "completedAt": null}
```

- `completed` é **obsoleto**: é derivado de `status` (`true` se e somente se `status` é `COMPLETED`) e sai do
  contrato no `/api/v1`. Use `status`. `completedAt` só existe quando a tarefa está concluída.
- `blocked` é derivado: a tarefa está aberta e tem dependência pendente.
- `createdAt` e `updatedAt` são do servidor. `updatedAt` muda em edição, mudança de estado e ao adicionar ou
  remover dependência da tarefa.

## GET /tasks

Sem parâmetros, devolve todas as tarefas. Com qualquer um dos parâmetros abaixo, devolve uma página:

| Parâmetro | Significado |
|---|---|
| `status` | Estado gravado (`BLOCKED` é derivado e retorna 422) |
| `priority` | Prioridade exata |
| `dueBefore` | Só tarefas com prazo anterior a este instante (ISO-8601) |
| `page` | Número da página, a partir de 0 (padrão 0) |
| `size` | Tarefas por página, de 1 a 500 (padrão 50) |

O cabeçalho `X-Total-Count` traz o total que passa no filtro, somando todas as páginas.

## Edição sem sobrescrever a de outra pessoa

Toda resposta com uma tarefa traz o cabeçalho `ETag`, que muda quando algo visível da tarefa muda. Envie-o em `If-Match`
no `PATCH /tasks/{id}`, no `PATCH /tasks/{id}/status` ou no `DELETE /tasks/{id}`: se a tarefa mudou desde a leitura, a
resposta é 412 `TASK_CHANGED` e nada é gravado. Se a outra edição for simultânea,
a resposta pode ser 409 `CONCURRENT_MODIFICATION`: nos dois casos, releia a tarefa. Sem `If-Match`, vale a última gravação.

## GET /tasks/{id}/history

```json
[{"at": "2026-12-02T12:00:00Z", "type": "CREATED", "field": null, "oldValue": null, "newValue": null},
 {"at": "2026-12-02T13:00:00Z", "type": "CHANGED", "field": "status", "oldValue": "PENDING", "newValue": "COMPLETED"}]
```

`type` é `CREATED`, `CHANGED` (uma entrada por campo) ou `DELETED`. Título e descrição aparecem sem os valores, para o
histórico não guardar texto que foi apagado. Mudanças anteriores a este recurso não aparecem.

## PATCH /tasks/{id}

Todos os campos são opcionais. Não altera o estado (use `/status`).

```json
{"title": "Novo título", "priority": 5, "description": "texto", "dueAt": "2026-12-06T18:00:00Z"}
```

| No corpo | `title`, `priority` | `description`, `dueAt` |
|---|---|---|
| campo ausente | não muda | não muda |
| `null` explícito | 422 (são obrigatórios) | **apaga** o valor |
| valor | troca | troca |

Ex.: `{"dueAt": null}` remove o prazo e mantém o resto. Corpo vazio não altera nada (nem `updatedAt`).

## DELETE /tasks/{id}

204 se excluiu. Se outras tarefas dependem dela, 409 `TASK_HAS_DEPENDENTS` com o ID em `taskId` e a lista em `dependents`; remova essas
dependências (ou exclua as dependentes) antes. Excluir uma tarefa leva junto as dependências que ela mesma declarava.

## Filas

`GET /tasks/pending`, `/tasks/urgent` e `/tasks/overdue` aceitam `now` (ISO-8601) para resultado reproduzível; sem ele
vale o relógio do servidor. Valor que não seja ISO-8601 devolve 400 (`MALFORMED_REQUEST`), como no corpo do `/rank`.

- `/tasks/pending`: `strategy` opcional (`BASIC`, padrão; `DEADLINE`; `CONTEXTUAL`) e `urgentWindowMinutes`
  (só `CONTEXTUAL`, padrão 30). Só entram tarefas abertas e não bloqueadas (em andamento entram).
- `/tasks/urgent`: pendentes com prazo em até `urgentWindowMinutes` (padrão 30) a partir de `now`, inclusive as já
  atrasadas, na ordem contextual (prioridade, depois prazo).
- `/tasks/overdue`: abertas com prazo anterior a `now`, **inclusive as bloqueadas**, do prazo mais antigo ao mais recente.

## Estados

`PATCH /tasks/{id}/status` com `{"status": "IN_PROGRESS"}`. Valores aceitos: `PENDING`, `IN_PROGRESS`,
`COMPLETED`, `CANCELLED`.

| De | Para |
|---|---|
| `PENDING` | `IN_PROGRESS`, `COMPLETED`, `CANCELLED` |
| `IN_PROGRESS` | `PENDING`, `COMPLETED`, `CANCELLED` |
| `COMPLETED` | `PENDING` (reabertura) |
| `CANCELLED` | nenhum (estado final) |

- `BLOCKED` não é um estado que se define: é derivado das dependências (ver abaixo). Pedir `BLOCKED` retorna 409.
- Uma tarefa com dependências pendentes não pode ir para `IN_PROGRESS` nem `COMPLETED` (409); pode ser cancelada.
- Transição inválida: 409 com `code` `INVALID_TASK_TRANSITION`, o estado gravado em `from`, o pedido em `to` e o motivo
  em `reason`: `DERIVED_STATUS` (pediu `BLOCKED`), `SAME_STATUS`, `FINAL_STATUS`, `NOT_ALLOWED` ou
  `PENDING_DEPENDENCIES`. Nos três motivos que vêm da tabela (`SAME_STATUS`, `FINAL_STATUS`, `NOT_ALLOWED`), `allowed`
  lista os destinos possíveis a partir de `from`.

## Dependências

`POST /tasks/{id}/dependencies` com `{"dependsOn": 1}` significa "a tarefa `{id}` depende da tarefa 1".

Resposta de `GET` e `POST`:

```json
{"id": 2, "dependsOn": [1], "pending": [1], "blocked": true}
```

- `dependsOn`: todas as dependências; `pending`: as que ainda não foram concluídas.
- `blocked`: a tarefa está aberta (não concluída nem cancelada) e tem alguma dependência pendente.
- Tarefas bloqueadas não aparecem em `/tasks/pending`. Ao concluir a última dependência pendente, a tarefa volta
  sozinha à fila.
- Reabrir uma dependência concluída bloqueia os dependentes abertos de novo.
- **Invariante: uma tarefa concluída nunca tem pré-requisito em aberto.** Por isso:
  - tarefa concluída ou cancelada não ganha dependências novas (409, `reason: CLOSED_TASK`; reabra-a antes);
  - não se reabre uma tarefa da qual dependem tarefas concluídas (409, `reason: COMPLETED_DEPENDENTS`, com os IDs
    em `dependents`); reabra as dependentes antes, de cima para baixo.
- Uma dependência **cancelada** continua bloqueando (só `COMPLETED` libera). Para destravar, cancele a dependente ou
  remova a dependência.

## POST /prioritization/rank

Ordena as tarefas enviadas e devolve os ids na ordem de execução. Não grava nada.

```json
{
  "strategy": "CONTEXTUAL",
  "now": "2026-12-02T12:00:00Z",
  "urgentWindowMinutes": 30,
  "tasks": [
    {"id": "calma", "priority": 5, "createdAt": "2026-12-01T00:00:00Z", "dueAt": "2026-12-02T20:00:00Z"},
    {"id": "urgente", "priority": 1, "createdAt": "2026-12-01T00:00:00Z", "dueAt": "2026-12-02T12:10:00Z"}
  ]
}
```

Resposta: `{"strategy":"CONTEXTUAL","now":"2026-12-02T12:00:00Z","ranked":["urgente","calma"]}`

- `strategy`: `BASIC` (prioridade; empates na ordem recebida), `DEADLINE` (prazo mais próximo primeiro) ou
  `CONTEXTUAL` (urgentes, prioridade, prazo, criação, id). Padrão: `CONTEXTUAL`.
- `now`: instante de referência. Informe-o para um resultado reproduzível; sem ele vale o horário do servidor, e a
  resposta devolve o valor usado.
- `urgentWindowMinutes`: só para `CONTEXTUAL`; padrão 30. Aceita frações (ex.: `0.5` = 30 s), até 12 casas
  decimais, convertidas com precisão de nanossegundo; o mesmo vale para o parâmetro de `/tasks/pending` e
  `/tasks/urgent`. Urgente é quem tem prazo em até essa janela (inclusive
  atrasadas).
- `tasks`: no máximo 10 000 por requisição (acima disso, 422; divida o lote).
- Cada tarefa: `id` (texto, único, até 100 caracteres) e `priority` (1 a 5) e `createdAt` obrigatórios; `status` (padrão `PENDING`),
  `dueAt` e `blocked` (padrão `false`) opcionais. Concluídas, canceladas e bloqueadas ficam fora do resultado.

## Erros

Todo erro, de qualquer origem, sai no mesmo formato: `error` (categoria), `code` (estável: use-o para decidir o que
fazer), `message` (legível) e, quando houver, campos extras. Erros de entrada trazem também `messages`, uma por campo.

| Situação | HTTP | Corpo |
|---|---|---|
| JSON malformado ou corpo ausente | 400 | `{"error":"ValidationError","code":"MALFORMED_REQUEST","message":"JSON malformado","messages":["JSON malformado"]}` |
| Valor que não converte para o tipo do campo (número, enum, instante), no corpo ou na query | 400 | `{"error":"ValidationError","code":"MALFORMED_REQUEST","message":"now: valor inválido 'ontem'","messages":["now: valor inválido 'ontem'"]}` |
| ID na rota não é número (ex.: `/tasks/abc`) | 400 | `{"error":"ValidationError","code":"MALFORMED_REQUEST","message":"id: valor inválido 'abc'","messages":["id: valor inválido 'abc'"]}` |
| Campo ausente ou fora das regras (Bean Validation) | 422 | `{"error":"ValidationError","code":"VALIDATION_FAILED","message":"priority: deve ser menor ou igual a 5","messages":["priority: deve ser menor ou igual a 5"]}` |
| Ids repetidos em `/prioritization/rank` | 422 | `{"error":"ValidationError","code":"VALIDATION_FAILED","message":"id repetido em tasks: a","messages":["id repetido em tasks: a"]}` |
| Tarefa inexistente | 404 | `{"error":"TaskNotFoundException","code":"TASK_NOT_FOUND","message":"tarefa 9 não encontrada","taskId":9}` |
| Dependência a remover não existe | 404 | `{"error":"DependencyNotFoundException","code":"DEPENDENCY_NOT_FOUND","message":"a tarefa 2 não depende da tarefa 1","taskId":2,"dependencyId":1}` |
| Excluir tarefa de que outras dependem | 409 | `{"error":"TaskHasDependentsException","code":"TASK_HAS_DEPENDENTS","message":"...","taskId":1,"dependents":[2,3]}` |
| ID já cadastrado | 409 | `{"error":"DuplicateTaskException","code":"DUPLICATE_TASK","message":"já existe uma tarefa com id 101","taskId":101}` |
| Transição de estado inválida ou dependências pendentes | 409 | `{"error":"InvalidTaskTransitionException","code":"INVALID_TASK_TRANSITION","message":"...","from":"COMPLETED","to":"IN_PROGRESS","reason":"NOT_ALLOWED","allowed":["PENDING"]}` |
| Dependência formaria um ciclo | 409 | `{"error":"CircularDependencyException","code":"CIRCULAR_DEPENDENCY","message":"dependência circular: 1 -> 3 -> 2 -> 1","cycle":["1","3","2","1"]}` |
| Tarefa concluída ou cancelada recebendo dependência | 409 | `{"error":"InvalidDependencyException","code":"INVALID_DEPENDENCY","message":"...","reason":"CLOSED_TASK","taskId":1,"dependencyId":2,"status":"COMPLETED"}` |
| Reabrir tarefa com dependentes concluídas | 409 | `{"error":"InvalidTaskTransitionException","code":"INVALID_TASK_TRANSITION","message":"...","from":"COMPLETED","to":"PENDING","reason":"COMPLETED_DEPENDENTS","dependents":[2]}` |
| A tarefa foi alterada por outra requisição ao mesmo tempo (releia e tente de novo) | 409 | `{"error":"ConcurrentModification","code":"CONCURRENT_MODIFICATION","message":"..."}` |
| `If-Match` de uma versão antiga da tarefa | 412 | `{"error":"TaskChangedException","code":"TASK_CHANGED","message":"...","taskId":1}` |
| O banco recusou a gravação por uma restrição (ex.: duas criações simultâneas com o mesmo ID) | 409 | `{"error":"DataConflict","code":"DATA_CONFLICT","message":"..."}` (detalhes só no log) |
| Corpo maior que o limite (1 MB; 4 MB no `POST /api/prioritization/rank`) | 413 | `{"error":"PayloadTooLarge","code":"PAYLOAD_TOO_LARGE","message":"..."}` (recusado antes de ler o corpo) |
| Sem conexão com o banco (tente de novo) | 503 | `{"error":"ServiceUnavailable","code":"DATABASE_UNAVAILABLE","message":"..."}` |
| Autodependência, duplicata ou dependência inexistente | 422 | `{"error":"InvalidDependencyException","code":"INVALID_DEPENDENCY","message":"1 depende de 99, que não existe","reason":"UNKNOWN_DEPENDENCY","taskId":1,"dependencyId":99}` |
| Rota inexistente, método ou tipo de conteúdo não suportado | 404 / 405 / 415 | `{"error":"MethodNotAllowed","code":"METHOD_NOT_ALLOWED","message":"..."}` (o 405 traz o cabeçalho `Allow`) |
| Falha inesperada no servidor | 500 | `{"error":"InternalError","code":"INTERNAL_ERROR","message":"erro interno; tente novamente mais tarde"}` (detalhes só no log) |

Campos extras dos erros de negócio: `cycle`, `dependents`, `taskId`, `dependencyId`, `from`/`to`, `reason`, `allowed`.
Em mensagens de entrada, valores com mais de 100 caracteres são cortados.

Em `INVALID_DEPENDENCY`, `reason` diz o motivo: `SELF_DEPENDENCY`, `DUPLICATE`, `UNKNOWN_TASK` ou
`UNKNOWN_DEPENDENCY` (422), ou `CLOSED_TASK` (409).

Campo desconhecido no corpo (ex.: `"titel"`) dá 400, assim como número no lugar do nome de um estado ou estratégia
(ex.: `"status": 3`).

Instantes (`dueAt`, `now`, `createdAt`) só em texto ISO-8601 com fuso: número ou texto vazio dá 400. Para apagar o
prazo, envie `null`.

Números são estritos: valor com casas decimais em campo inteiro (ex.: `"priority": 3.7`) dá 400 em vez de ser
truncado.

No ciclo, `cycle` lê-se "1 depende de 3, que depende de 2, que depende de 1".

## Exemplo completo

Cadastrando as tarefas do enunciado (101 a 105, sendo 103 concluída) e consultando `/tasks/pending`,
o resultado é `[102,104,101,105]`.
