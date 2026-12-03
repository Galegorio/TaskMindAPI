# TaskMindAPI — Requisitos

Estado: **proposta para aprovação** (itens marcados como "decisão" dependem de confirmação do autor).

## 1. Propósito

O TaskMindAPI é uma API genérica de gerenciamento, organização e priorização de tarefas. Ele deve funcionar
para qualquer aplicação consumidora (logística, tarefas pessoais, uma empresa) sem conhecer o domínio dela.

Conceitos como entregador, veículo, rota e capacidade de carga **não existem** na API. Pertencem ao
TaskMindLogistics (ver `INTEGRACAO_LOGISTICS.md`).

## 2. Escopo

Dentro do escopo:

- Tarefas com ciclo de vida (estados e transições validadas pelo domínio).
- Priorização previsível e explicável, com estratégias intercambiáveis.
- Dependências entre tarefas (grafo dirigido, sem ciclos).
- Isolamento entre aplicações consumidoras por *workspace*.
- Autenticação entre serviços (API Key por aplicação no MVP).
- Persistência durável (PostgreSQL), migrações versionadas, idempotência e histórico.

Fora do escopo por enquanto (ver seção 12 do plano): interface visual, IA, integração com Google Tasks,
app mobile, SDKs, Redis/Kafka/RabbitMQ/Kubernetes/Elasticsearch, usuários humanos e permissões complexas.

## 3. Requisitos funcionais

| ID | Requisito | Versão |
|---|---|---|
| RF-01 | Criar, consultar, listar (com paginação e filtros), atualizar parcialmente e excluir tarefas | v0.3 |
| RF-02 | Mudar o estado de uma tarefa respeitando as regras de transição; transição inválida retorna 409 | v0.3 |
| RF-03 | Listar pendentes ordenadas pela estratégia de priorização escolhida | v0.4 |
| RF-04 | Listar tarefas urgentes e atrasadas | v0.4 |
| RF-05 | Priorizar uma coleção enviada pelo cliente, sem persistir (`/prioritization/rank`) | v0.4 |
| RF-06 | Declarar, consultar e remover dependências; rejeitar autodependência, duplicata, inexistente e ciclo | v0.4 |
| RF-07 | Reavaliar dependentes quando uma tarefa é concluída | v0.4 |
| RF-08 | Criar e consultar workspaces; toda tarefa pertence a um workspace | v0.5 |
| RF-09 | Autenticar consumidores e autorizar acesso somente aos workspaces associados | v0.5 |
| RF-10 | Aceitar `Idempotency-Key` na criação; mesma chave com conteúdo diferente é rejeitada | v0.6 |
| RF-11 | Registrar histórico de mudanças por tarefa e permitir consultá-lo | v0.6 |

## 4. Requisitos não funcionais

| ID | Requisito |
|---|---|
| RNF-01 | Ordenação determinística: mesma entrada, mesma saída (desempate final por identificador). |
| RNF-02 | Complexidade da priorização O(n log n); detecção de ciclos O(V+E). |
| RNF-03 | Domínio independente do Spring: regras de negócio testáveis sem subir contexto. |
| RNF-04 | Consistência entre instâncias garantida pelo banco (constraints, transações, versão otimista), não por `synchronized`. |
| RNF-05 | Erros em formato único (`status`, `code`, `detail`, `instance`). |
| RNF-06 | Contrato versionado (`/api/v1`) e documentado (OpenAPI). |
| RNF-07 | Segredos fora do código (variáveis de ambiente / secrets do CI). |
| RNF-08 | Build reproduzível (Maven Wrapper) e CI com testes, cobertura e análise estática. |
| RNF-09 | Observabilidade: logs estruturados, health de liveness/readiness e métricas. |

## 5. Decisões já tomadas

- **Sem IA na priorização.** A ordem precisa ser previsível, testável e explicável. IA, se vier, só interpreta
  texto e produz *propostas* que passam pelo validador do domínio (v1.1+).
- **PostgreSQL** na API; o SQLite do Logistics permanece como está.
- **Evolução, não reescrita:** a arquitetura em camadas atual é mantida e estendida.

## 6. Decisões em aberto

| # | Questão | Proposta |
|---|---|---|
| D-01 | Versionamento: o `pom.xml` declarava `1.0.0`, mas o plano chama o estado atual de v0.1 | **Decidido:** `0.x` até a integração estar estável; o `pom.xml` está em `0.1.0-SNAPSHOT` |
| D-02 | `BLOCKED` como estado armazenado ou derivado | Derivado das dependências (ver `MODELO_DOMINIO.md`) |
| D-03 | Contrato de `GET /tasks/pending`: hoje devolve só IDs | No `/api/v1` devolver objetos paginados; o formato atual some junto com o `/api` antigo |
| D-04 | Identificador: inteiro informado pelo cliente hoje, UUID depois | UUID gerado pelo servidor + `externalId` opcional |
