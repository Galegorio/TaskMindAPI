# TaskMind — Plano de desenvolvimento

Marque os itens conforme concluir. Total: **95 itens**. As versões (v0.x) estão definidas em
`CRITERIOS_ACEITACAO.md`. Os itens das seções 2 a 11 foram detalhados a partir do plano técnico e podem ser
ajustados; os números por seção (6, 6, 10, 10, 10, 9, 8, 10, 8, 10, 8) foram mantidos.

Progresso: **57/95**. Itens *parciais* ainda não contam. Pendentes por decisão ou dependência: UUID (3.10), workspaces e segurança (6), `/api/v1` (4.2), paginação (4.10), contratos avançados (7), IA (fora do escopo), frontend (11).

## 1. Planejamento — 6/6
- [x] 1.1 Definir propósito e escopo do TaskMindAPI (`REQUISITOS.md`)
- [x] 1.2 Criar REQUISITOS.md
- [x] 1.3 Criar ARQUITETURA.md
- [x] 1.4 Criar MODELO_DOMINIO.md
- [x] 1.5 Criar INTEGRACAO_LOGISTICS.md
- [x] 1.6 Definir critérios de aceitação da primeira versão (`CRITERIOS_ACEITACAO.md`)

## 2. Preparação do projeto — 4/6 (v0.2)
- [x] 2.1 Decidir o versionamento (D-01) e ajustar a versão no `pom.xml` — *`0.1.0-SNAPSHOT`*
- [x] 2.2 Adicionar Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/`) e usá-lo no CI
- [ ] 2.3 Reorganizar pacotes (`domain/model`, `domain/exception`, `web/controller`, `web/dto`) sem mudar comportamento
- [x] 2.4 Migrar `application.properties` para `application.yml` + perfis `dev` e `prod` — *feito com `application.properties` por perfil (`-dev`, `-prod`) em vez de YAML*
- [x] 2.5 Criar `.env.example` e garantir que `.env` está no `.gitignore`
- [ ] 2.6 Fixar a versão do Spring Boot e revisar dependências

## 3. Persistência — 9/10 (v0.2)
- [x] 3.1 Adicionar Spring Data JPA, driver PostgreSQL e Flyway — *JPA com `EntityManager`; o PostgreSQL é obrigatório (sem fallback em memória)*
- [x] 3.2 `docker-compose.yml` com PostgreSQL para desenvolvimento — *`docker compose up -d db`; ou `./mvnw spring-boot:test-run`, que sobe o banco com Testcontainers*
- [x] 3.3 Migração `V1__tasks.sql` com constraints (prioridade 1–5, obrigatórios) e índices — *também estado válido, `completed_at` só em `COMPLETED`, sem autodependência, índices parciais de abertas e concluídas*
- [x] 3.4 Interface `TaskRepository` na camada de serviço/domínio — *`InMemoryTaskRepository` ficou como implementação de referência para testes*
- [x] 3.5 Entidade JPA, mapeador e implementação do repositório em `persistence/` — *`TaskEntity` e `JpaTaskRepository`*
- [x] 3.6 Trocar o armazenamento em memória pelo repositório JPA
- [x] 3.7 `@Transactional` nos serviços apropriados — *escrita transacional, leitura `readOnly`; regras entre tarefas serializadas por advisory lock do PostgreSQL*
- [x] 3.8 Testes de repositório com Testcontainers + PostgreSQL — *`JpaTaskRepositoryTest` estende o teste de contrato*
- [x] 3.9 Remover `clear()` e limpar o banco por fixture nos testes — *`TRUNCATE` via `@Sql` na anotação `@IntegrationTest`*
- [ ] 3.10 Migração para UUID gerado pelo servidor + `externalId` (D-04)

## 4. Gerenciamento de tarefas — 8/10 (v0.3)
- [x] 4.1 DTOs de entrada e saída e mapeadores (`TaskRequest`, `TaskResponse`)
- [ ] 4.2 Prefixo `/api/v1` em todas as rotas
- [x] 4.3 `GET /tasks/{id}` (sob `/api`; vira `/api/v1` no item 4.2)
- [x] 4.4 `PATCH /tasks/{id}` com `UpdateTaskRequest`
- [x] 4.5 `DELETE /tasks/{id}` com validação de dependentes
- [x] 4.6 Enum `TaskStatus` e regras de transição no domínio (409 em transição inválida)
- [x] 4.7 `PATCH /tasks/{id}/status`
- [x] 4.8 Campos `createdAt`, `updatedAt`, `dueAt`, `completedAt`, `description`
- [x] 4.9 Validação de título e descrição (`@NotBlank`, `@Size` e no domínio) — *limites em `Task` (título 200, descrição 2000), usados pelos DTOs e validados também em `Task` e `StoredTask`*
- [ ] 4.10 Listagem paginada com filtros (estado, prioridade, prazo)

## 5. Priorização e dependências — 9/10 (v0.4)
- [x] 5.1 Interface `PrioritizationStrategy`
- [x] 5.2 `BasicPriorityStrategy` (comportamento atual, com testes de regressão)
- [x] 5.3 `DeadlinePriorityStrategy`
- [x] 5.4 `ContextualPriorityStrategy` (chave de `MODELO_DOMINIO.md`)
- [x] 5.5 `GET /tasks/pending`, `/tasks/urgent`, `/tasks/overdue` usando a estratégia — *`/pending` aceita `strategy`, `now` e `urgentWindowMinutes`*
- [x] 5.6 `POST /prioritization/rank` sem persistência (aceita janela de urgência e "agora")
- [x] 5.7 Migração `task_dependencies` e repositório — *ordem preservada; fechamento do grafo por consulta recursiva*
- [x] 5.8 Endpoints de dependências (`POST`, `GET`, `DELETE`)
- [ ] 5.9 Validação: autodependência, duplicata, inexistente, entre workspaces e ciclo (Kahn, com o caminho do ciclo na mensagem) — *parcial: validação ligada ao serviço e aos endpoints (422 para autodependência, duplicata e inexistente; 409 com o caminho do ciclo); falta a regra entre workspaces, que depende da seção 6*
- [x] 5.10 Reavaliar dependentes ao concluir; `blocked` derivado na resposta — *parcial: o bloqueio é recalculado a cada consulta, então concluir uma tarefa libera as dependentes; `blocked` aparece em `/tasks/{id}/dependencies`, e também no `TaskResponse`*

## 6. Workspaces e segurança — 0/9 (v0.5)
- [ ] 6.1 Migração de `workspaces` e `workspace_id` em `tasks`
- [ ] 6.2 Endpoints de workspaces (`POST`, `GET`, `GET /{id}`, `PATCH`)
- [ ] 6.3 Migração de `api_clients` e `workspace_clients`
- [ ] 6.4 API Key por aplicação, armazenada como hash
- [ ] 6.5 Spring Security: autenticação por API Key (401)
- [ ] 6.6 Autorização por workspace
- [ ] 6.7 Isolamento nas consultas; recurso de outro workspace devolve 404
- [ ] 6.8 CORS por ambiente
- [ ] 6.9 Segredos como secrets do CI e Dependabot

## 7. Confiabilidade e contratos — 3/8 (v0.6)
- [ ] 7.1 Erro uniforme (`ProblemDetail` ou DTO com `status`, `code`, `detail`, `instance`)
- [x] 7.2 Expandir `ApiExceptionHandler` para todos os tipos de exceção — *estende `ResponseEntityExceptionHandler`: JSON malformado, 404 de rota, 405, 415 e 500 saem no formato da API*
- [x] 7.3 Controle otimista com `@Version` (409 em conflito) — *409 `CONCURRENT_MODIFICATION`; ainda sem `ETag`/`If-Match` para o cliente*
- [ ] 7.4 Tabela `idempotency_keys` e `Idempotency-Key` na criação, gravados atomicamente com a operação
- [ ] 7.5 Rejeitar mesma chave com conteúdo diferente
- [ ] 7.6 Tabela `task_history` gravada na mesma transação
- [ ] 7.7 `GET /tasks/{id}/history`
- [x] 7.8 Springdoc OpenAPI e Swagger UI — *desligados no perfil `prod`*

## 8. Testes e desempenho — 4/10 (v0.6)
- [ ] 8.1 Testes unitários do domínio e serviços com Mockito
- [x] 8.2 Testes de controller com MockMvc (formatos, códigos HTTP, casos inválidos)
- [x] 8.3 Testes de integração com Testcontainers — *todos os testes Spring rodam contra PostgreSQL 16*
- [ ] 8.4 Testes de concorrência com `ExecutorService` — *parcial: `TaskServiceConcurrencyTest` com PostgreSQL real (ciclo em anel, concluir × reabrir, excluir × depender); falta cobrir o controller*
- [x] 8.5 JaCoCo com limite mínimo de cobertura — *95% das linhas, 90% dos ramos, no `verify`*
- [ ] 8.6 SpotBugs no build
- [ ] 8.7 Benchmarks JMH (priorização e detecção de ciclos)
- [ ] 8.8 Teste de carga HTTP
- [x] 8.9 Ordenação no banco ou fora da seção crítica — *a ordenação roda fora da seção crítica, sobre cópias*
- [ ] 8.10 CI: integração, cobertura e análise estática — *parcial: o CI roda Checkstyle, testes e cobertura e constrói a imagem; os testes de integração (Testcontainers) já rodam nele; falta SpotBugs (8.6)*

## 9. Infraestrutura — 6/8 (v0.7)
- [x] 9.1 Spring Boot Actuator: liveness e readiness
- [ ] 9.2 Logs estruturados (SLF4J + Logback, formato JSON em produção)
- [ ] 9.3 Métricas com Micrometer
- [x] 9.4 Perfis `dev` e `prod` completos — *perfis `dev` e `prod`; sem logs estruturados*
- [x] 9.5 `Dockerfile`
- [x] 9.6 `docker-compose.yml` completo (API + banco) — *a API espera o healthcheck do banco*
- [x] 9.7 Exposição controlada de `/actuator` e `/swagger-ui` — *`prod` expõe só `health` e desliga o OpenAPI*
- [x] 9.8 Documentação de execução e de variáveis de ambiente — *`EXECUCAO.md`*

## 10. Integração com Logistics — 8/10 (v0.8)
- [x] 10.1 Esqueleto `app/integrations/taskmind/`
- [x] 10.2 Configurações `TASKMIND_API_*` validadas em `Settings` — *sem `API_KEY`/`WORKSPACE_ID` porque a API ainda não tem autenticação; acrescentam-se com a seção 6*
- [x] 10.3 `client.py` com httpx, timeout e retentativa só em operação segura — *com `urllib` da biblioteca padrão, em vez de httpx (nenhuma dependência nova)*
- [x] 10.4 `models.py` com os contratos da API
- [x] 10.5 `mapper.py` (pedido → tarefa, com época de referência para minutos → Instant)
- [x] 10.6 `exceptions.py` e fallback para o ranking local
- [x] 10.7 Modo experimental: comparar ranking local e da API, registrar diferenças
- [x] 10.8 Testes de contrato com servidor fake — *servidor fake local em `http.server`*
- [ ] 10.9 Teste de integração com a API real via Docker Compose
- [ ] 10.10 Decisão documentada: manter, ampliar ou descartar a integração

## 11. Frontend e finalização — 0/8 (v0.9 → v1.0)
- [ ] 11.1 Revisar README, docs e critérios de aceitação
- [ ] 11.2 Esqueleto do TaskMindFrontend
- [ ] 11.3 Tela de listagem e criação de tarefas
- [ ] 11.4 Tela da fila de pendências
- [ ] 11.5 Visualização de dependências
- [ ] 11.6 Demonstração do Logistics usando a API
- [ ] 11.7 Congelar contrato `/api/v1` e publicar o OpenAPI
- [ ] 11.8 Release v1.0 e tags

## Fora do escopo por enquanto
Interface visual avançada, IA, Google Tasks, app mobile, SDKs, novos algoritmos logísticos, migração do
SQLite do Logistics, infraestrutura distribuída, outros projetos do ecossistema.
