# Integração TaskMindAPI ↔ TaskMindLogistics

## 1. Princípio

Cada sistema é dono dos próprios dados. O Logistics **não** passa a depender da API para funcionar: os
algoritmos e testes que ele já tem permanecem. A integração entra primeiro em modo experimental.

## 2. Quem faz o quê

| Responsabilidade | TaskMindAPI | TaskMindLogistics |
|---|---|---|
| Tarefas, priorização e dependências genéricas | Sim | Consome / pode consumir |
| Workspaces e autenticação de consumidores | Sim | Utiliza |
| Pedidos, entregadores, capacidade | Não | Sim |
| Rotas (Dijkstra), distribuição, simulação, replanejamento | Não | Sim |

## 3. Primeira integração: ranking sem persistência

1. O Logistics reúne os pedidos elegíveis.
2. Converte cada pedido em uma tarefa genérica e chama `POST /api/v1/prioritization/rank`.
3. Recebe o ranking genérico.
4. Aplica suas regras especializadas (rota, capacidade, disponibilidade, distribuição).

Modo experimental: o Logistics calcula o ranking local **e** o da API, compara e registra diferenças em log.
Só se a comparação mostrar equivalência (ou diferença explicável) e algum ganho, decide-se se a API substitui
parte do processamento local.

## 4. Mapeamento pedido → tarefa

| Pedido (Logistics) | Tarefa (API) | Observação |
|---|---|---|
| `id` | `externalId` | Chave de correlação |
| `title` | `title` | |
| `priority` (1–5) | `priority` | Mesma escala |
| `deadline` (minutos) | `dueAt` (Instant) | Exige uma **época de referência** configurável: `dueAt = época + deadline min` |
| `created_at` (minutos) | `createdAt` | Mesma época |
| `dependencies` | dependências por `externalId` | |
| `status` | `status` | `pending/assigned/in_transit` → `PENDING`/`IN_PROGRESS`; `delivered` → `COMPLETED`; `cancelled` → `CANCELLED`; `blocked` é derivado |
| `weight`, `destination` | não enviados | Conceitos do Logistics |

A janela de urgência do ranking da API deve ser a mesma do Logistics (`TASKMIND_URGENT_WINDOW`), senão as
duas ordens divergem por configuração e não por defeito. O endpoint de ranking aceita a janela e o "agora" como
parâmetros, para que o resultado seja reproduzível.

**Unidade e precisão da janela:** minutos decimais nos dois lados (o Logistics usa `float`; a API recebe
`BigDecimal`, até 12 casas, e converte para `Duration` com precisão de nanossegundo). Os instantes trafegam com até
microssegundos (`datetime` do Python). Antes, a API usava minutos inteiros e o Jackson truncava `30.5` para `30` sem
avisar; hoje número quebrado em campo inteiro dá 400.

### Validação da resposta e fallback

O cliente só aceita a resposta que corresponde **ao pedido enviado**; qualquer desvio é tratado como quebra de
contrato (`TaskMindApiResponseError`) e o Logistics segue com o ranking local:

- `strategy` igual à pedida e `now` igual ao instante enviado (comparados como instantes, não como texto);
- `ranked` sem repetidos e com exatamente os ids elegíveis enviados (abertos e desbloqueados);
- corpo em UTF-8 válido (outra codificação não é repetida: não é falha transitória).

Antes do envio, o pedido é conferido contra os limites da API (`TaskMindApiRequestError`, sem chamada):

| Situação | Comportamento |
|---|---|
| Mais de 10 000 tarefas | Não envia. Dividir em lotes não preserva a ordem global (uma urgente do segundo lote deveria vir antes de todo o primeiro), então a comparação é pulada e vale o ranking local. |
| Id com mais de 100 caracteres | Não envia; ranking local. |
| Minutos que saem do intervalo do `datetime` (anos 1–9999), infinitos ou NaN | Não envia; ranking local. |

## 5. Camada no Logistics (implementada)

```
app/integrations/taskmind/
├── __init__.py
├── client.py       # requisições HTTP com urllib (biblioteca padrão), timeout e retentativa
├── models.py       # contratos da API Java
├── mapper.py       # pedido → tarefa, ranking → ordem de pedidos
├── comparison.py   # modo experimental: compara o ranking local com o da API
└── exceptions.py   # falhas de comunicação
```

- Só pedidos candidatos (`pending`/`blocked`) são enviados; dependência não entregue vira `blocked=true`.
- Retentativas (padrão 2) só em falha de conexão, timeout e 5xx; 4xx nunca é repetido. O ranking não grava nada
  na API, então repetir é seguro. Operações que gravam exigirão `Idempotency-Key` quando existirem.
- Modo experimental (`experimental_rank`): devolve **sempre** o ranking local; com a integração ligada, consulta a
  API, compara e registra no log (`taskmind.integration`) se são idênticos ou onde divergem. Se a API falhar,
  registra aviso e segue só com o local. Usado em `python -m app.cli` e em `GET /rank`.

## 6. Configuração no Logistics

```
TASKMIND_API_ENABLED=false
TASKMIND_API_URL=http://localhost:8080
TASKMIND_API_TIMEOUT=5
TASKMIND_API_EPOCH=2026-01-01T00:00:00Z
```

Desligada por padrão. Com `TASKMIND_API_ENABLED=false` o Logistics se comporta exatamente como antes. As variáveis
passam pela validação de `Settings` (mensagem com o nome da variável). `TASKMIND_API_EPOCH` é o instante que
corresponde ao minuto 0 do Logistics. `TASKMIND_API_KEY` e `TASKMIND_WORKSPACE_ID` entram quando a API ganhar
autenticação e workspaces (seção 6 do roadmap).

Para testar de ponta a ponta: suba a API (`./mvnw spring-boot:test-run`, que traz um PostgreSQL descartável, ou `docker compose up -d --build`) e rode
`TASKMIND_API_ENABLED=1 python -m app.cli --time 100`; a última linha da fila mostra a comparação.

## 7. Riscos

| Risco | Mitigação |
|---|---|
| API fora do ar derruba o Logistics | Integração opcional; falha cai no ranking local e é registrada |
| Rankings divergem | Modo experimental com comparação antes de qualquer substituição |
| Contrato muda e quebra o cliente | Versionamento `/api/v1`, testes de contrato com servidor fake |
| Segredo no código | `TASKMIND_API_KEY` só por variável de ambiente |
