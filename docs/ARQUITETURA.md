# TaskMindAPI — Arquitetura

## 1. Princípio

O domínio não conhece Spring, HTTP nem banco. As camadas externas dependem do domínio, nunca o contrário.

```
 web (controller, dto, erros)  ──►  service (casos de uso, @Transactional)  ──►  domain (modelo, regras, priorização)
                                                  │                                      ▲
                                                  ▼                                      │
                                      repository (interfaces)  ◄── persistence (JPA, entity, mapper)
```

## 2. Estado atual

| Peça | Situação | Limitação |
|---|---|---|
| `domain/` (`Task`, `enums`, `dependency`, `exception`, `prioritization`) | Regras puras: transições de `TaskStatus`, `DependencyGraph` (ciclos com o caminho), três `PrioritizationStrategy`, `Urgency`; exceções estendem `DomainException` (`code`, `kind`, `details`) | `PendingTasks` é legado, coberto por testes mas fora da API |
| `repository/` | Interface `TaskRepository` com contrato documentado e testado (`TaskRepositoryContractTest`); `StoredTask` valida suas invariantes; `InMemoryTaskRepository` só para testes e referência | — |
| `persistence/` | `TaskEntity` e `JpaTaskRepository` sobre PostgreSQL; esquema por Flyway (`V1__tasks.sql`) com constraints e índices parciais; `@Version`; advisory lock transacional para regras entre tarefas; fechamento do grafo por `WITH RECURSIVE` | IDs ainda vêm do cliente (item 3.10) |
| `service/TaskService` | Casos de uso transacionais (leitura `readOnly`); tempo vindo do bean `Clock`; `TaskView` e `DependencyInfo` com `blocked` derivado; usa consultas específicas (abertas, dependentes, concluídas, fechamento) | `GET /tasks` ainda lê tudo (sem paginação, item 4.10) |
| `web/` | DTOs de entrada e saída (`TaskResponse`, `DependencyResponse`, `RankResponse`); Bean Validation com os limites do domínio | Prefixo `/api` (ainda não `/api/v1`); sem paginação |
| `ApiExceptionHandler` | Estende `ResponseEntityExceptionHandler`: todo erro (negócio, validação, JSON malformado, rota, método, 500) sai com `error`, `code` e `message` | Formato próprio, ainda não `ProblemDetail` (item 7.1) |
| Build e entrega | Maven Wrapper, Checkstyle, JaCoCo (limite mínimo), OpenAPI fora de `prod`, CI com `verify` (testes contra PostgreSQL via Testcontainers), imagem Docker e `docker-compose.yml` | Sem SpotBugs (item 8.6) |

## 3. Estrutura alvo

Não precisa existir inteira agora. Cada pasta nasce quando a etapa do roadmap que a exige for feita.

```
src/main/java/com/taskmind/api/
├── domain/        model/ enums/ exception/ prioritization/
├── service/
├── repository/              (interfaces; o domínio define o que precisa)
├── persistence/   entity/ mapper/   (JPA)
├── web/           controller/ dto/ exception/
├── security/
├── config/
└── TaskMindApiApplication.java
src/main/resources/  db/migration/ (Flyway), application.yml, application-dev.yml, application-prod.yml
```

## 4. Decisões

| Decisão | Motivo | Alternativa descartada |
|---|---|---|
| Interface `TaskRepository` e JPA em `persistence` (feito) | Regras testáveis sem banco; troca de persistência isolada | Usar `JpaRepository` direto no serviço |
| DTOs de entrada e saída com mapeadores (feito) | Contrato HTTP estável mesmo se o modelo mudar | Devolver entidade/record de domínio |
| Flyway com SQL versionado; `ddl-auto=validate` (nunca `update` em produção) | Esquema reproduzível e revisável | Hibernate gerando o esquema |
| Concorrência por constraint + transação + `@Version` + advisory lock (feito) | Vale entre várias instâncias; o lock só cobre operações que validam várias tarefas | `synchronized` (só vale numa JVM); `SERIALIZABLE` em tudo (retentativas em toda escrita) |
| Testes Spring sempre contra PostgreSQL (Testcontainers), limpos por `TRUNCATE` antes de cada teste (feito) | O que roda nos testes é o banco de produção; sem `clear()` na API | H2 em modo PostgreSQL (dialeto diferente) |
| Priorização por `PrioritizationStrategy` (feito) | Cada consumidor escolhe a estratégia sem mexer no núcleo | `if/else` no serviço |
| Ciclos com Kahn ou DFS iterativa (feito, sem recursão) | O(V+E), sem estouro de pilha em grafos grandes | DFS recursiva |
| Ordenação fora da seção crítica / no banco (feito: ordena cópias) | Não bloquear escritas durante um sort | `synchronized` em volta do sort |
| API Key por aplicação (hash armazenado) no MVP | Simples e suficiente entre serviços | OAuth2 desde o início (fica para depois) |

## 5. Fluxo: criar tarefa

1. `TaskController` valida o DTO (`@Valid`) e identifica o workspace autorizado.
2. `TaskService` (em `@Transactional`) aplica as regras do domínio e chama `TaskRepository.save`.
3. `persistence` converte para entidade, grava; constraints do banco são a última linha de defesa.
4. O serviço registra no histórico na mesma transação.
5. O controller devolve `TaskResponse` (201).

## 6. Fluxo: priorizar sem persistir

`POST /api/v1/prioritization/rank` recebe uma coleção, valida, chama a `PrioritizationStrategy` escolhida e
devolve a ordem com o motivo de cada posição. Nada é gravado. É o ponto de integração do Logistics.

## 7. Ambientes

`application.yml` com o comum; `application-dev.yml` e `application-prod.yml` por perfil Spring.
Credenciais só por variável de ambiente (modelo em `.env.example`).
