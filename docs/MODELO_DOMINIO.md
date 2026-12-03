# TaskMindAPI — Modelo de domínio

## 1. Tarefa

Hoje: `record Task(int id, String title, int priority, boolean completed)`.

Modelo alvo:

| Atributo | Tipo | Regra |
|---|---|---|
| `id` | UUID | Gerado pelo servidor |
| `workspaceId` | UUID | Obrigatório; a tarefa nunca muda de workspace |
| `externalId` | String | Opcional; referência no sistema consumidor; único dentro do workspace |
| `title` | String | Obrigatório, não vazio, no máximo 200 caracteres (valor proposto) |
| `description` | String | Opcional, limite de tamanho |
| `priority` | Integer | 1 a 5 |
| `status` | TaskStatus | Ver seção 2 |
| `createdAt` / `updatedAt` | Instant | Definidos pelo servidor |
| `dueAt` | Instant | Opcional; sem prazo = não urgente e prazo indefinido |
| `completedAt` | Instant | Preenchido ao concluir; limpo ao reabrir |
| `version` | Long | Controle otimista de concorrência |

Dependências ficam numa estrutura separada (`task_dependencies`), não dentro da tarefa.

## 2. Estados e transições

O enum `TaskStatus` tem os cinco valores do plano: `PENDING`, `IN_PROGRESS`, `BLOCKED`, `COMPLETED` e `CANCELLED`.
Só `BLOCKED` não pode ser gravado (`isPersistable()`).

`BLOCKED` **é derivado**, nunca gravado nem aceito como destino de uma transição: `TaskStatus.effective(estado, temDependenciasPendentes)`
devolve `BLOCKED` para tarefas abertas com alguma dependência não concluída. Guardar o estado duplicaria uma informação
que o grafo já dá e abriria espaço para inconsistência (decisão D-02 em aberto; ver `REQUISITOS.md`). A resposta da API
exporá `blocked: true|false`.

| De \ Para | PENDING | IN_PROGRESS | COMPLETED | CANCELLED |
|---|---|---|---|---|
| PENDING | — | sim, se não bloqueada | sim, se não bloqueada | sim |
| IN_PROGRESS | sim | — | sim | sim |
| COMPLETED | sim (reabertura explícita) | não | — | não |
| CANCELLED | não | não | não | — |

Regras:

- Concluída não volta a `IN_PROGRESS` sem passar pela reabertura (`PENDING`).
- **Invariante:** tarefa concluída nunca tem pré-requisito em aberto. Concluir exige as dependências concluídas;
  tarefa encerrada não ganha dependência nova; não se reabre tarefa da qual dependem tarefas concluídas.
- Bloqueada não inicia nem conclui.
- Cancelada é final e nunca aparece na fila de pendências.
- Transição inválida: HTTP 409, `code: INVALID_TASK_TRANSITION`.
- A validação mora no domínio, não no controller.

## 3. Priorização

Elegível = não concluída, não cancelada e não bloqueada.

Chave de ordenação (estratégia contextual):

```
( nao_urgente, -prioridade, prazo, createdAt, id )
```

| Critério | Detalhe |
|---|---|
| Urgente | `dueAt - agora` dentro da janela de urgência (configurável; padrão proposto 30 min, igual ao Logistics) |
| Prioridade | Maior primeiro |
| Prazo | Menor tempo restante primeiro; sem prazo vai depois de todos com prazo |
| Criação | Mais antiga primeiro |
| Identificador | Desempate final determinístico |

Estratégias: `BasicPriorityStrategy` (comportamento atual: prioridade, empate pela ordem de cadastro),
`DeadlinePriorityStrategy` (prazo mais próximo primeiro, sem prazo por último; desempate por prioridade, criação e id — definição minha, o plano não a detalha) e `ContextualPriorityStrategy` (a chave acima). Elegíveis nas três: tarefas `PENDING` ou `IN_PROGRESS` sem bloqueio.

Atenção: com UUID, o desempate por `id` não reproduz a ordem de cadastro. Por isso `createdAt` vem antes de
`id` na chave, e precisa ter resolução suficiente (ou um número de sequência) para não empatar em criações
simultâneas.

## 4. Dependências

- Grafo dirigido: A depende de B significa aresta B → A.
- Rejeitar: autodependência, duplicata (constraint única), tarefa inexistente, dependência entre workspaces
  diferentes e qualquer aresta que feche um ciclo (Kahn ou DFS iterativa, O(V+E)).
- Ao concluir uma tarefa, reavaliar os dependentes.
- Excluir tarefa que outras dependem dela: bloquear (409) ou exigir remoção explícita das arestas.

## 5. Workspace

Contexto que isola tarefas de aplicações diferentes. MVP: `id`, `name` e associação com consumidores
autorizados (`api_clients` ↔ `workspace_clients`). Sem equipes, cargos ou permissões granulares.
Consulta a recurso de outro workspace devolve 404 (não 403), para não revelar que ele existe.

## 6. Tabelas

| Tabela | Prioridade |
|---|---|
| `tasks`, `workspaces`, `task_dependencies` | Essencial |
| `api_clients`, `workspace_clients` | Essencial para autenticação e autorização |
| `task_history`, `idempotency_keys` | Recomendada |
| `users` | Posterior |

Constraints: prioridade entre 1 e 5, chaves estrangeiras, unicidade de `(workspace_id, external_id)` e de
dependência, campos obrigatórios. Índices por workspace, estado, prioridade e prazo. O SQL definitivo é
definido na implementação (Flyway).
