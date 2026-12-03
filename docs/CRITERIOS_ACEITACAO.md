# TaskMindAPI — Critérios de aceitação

A "primeira versão" é a **v0.3**: a API deixa de ser protótipo em memória e passa a ser um serviço que guarda
dados de verdade e permite operar sobre eles. As versões seguintes acrescentam capacidades sem quebrar essa base.

Cada critério deve poder ser verificado por teste automatizado ou comando documentado.

## v0.2 — Arquitetura e persistência

- [ ] Reiniciar a aplicação não apaga tarefas (teste com PostgreSQL real via Testcontainers).
- [x] `TaskService` não guarda estado em memória; usa `TaskRepository`.
- [x] Esquema criado só por migrações Flyway; `ddl-auto=validate`.
- [x] Controller não devolve o modelo de domínio; usa DTOs.
- [x] `clear()` público removido; testes limpam o banco por fixture.
- [ ] `./mvnw verify` passa em máquina limpa (Maven Wrapper).

## v0.3 — CRUD e estados (primeira versão)

- [ ] Criar, consultar por id, listar (paginado, com filtros), atualizar parcialmente e excluir.
- [ ] Transições de estado conforme `MODELO_DOMINIO.md`; inválida retorna 409 com `code`.
- [ ] Tarefa concluída ou cancelada nunca aparece em `/tasks/pending`.
- [ ] Título, prioridade e IDs validados; erros no formato único.
- [ ] Todas as rotas sob `/api/v1`.
- [ ] Documentação interativa (OpenAPI) reflete o contrato real.

## v0.4 — Priorização e dependências

- [ ] A ordem de `/tasks/pending` é determinística e coberta por testes de propriedade ou tabela de casos.
- [ ] Ciclo, autodependência, duplicata e dependência inexistente são rejeitados com mensagem clara (o ciclo
      informa o caminho).
- [ ] Concluir uma tarefa libera as dependentes na mesma transação.
- [ ] `/prioritization/rank` não grava nada no banco (teste verifica).

## v0.5 — Workspaces e segurança

- [ ] Sem credencial: 401. Credencial sem acesso ao workspace: 404.
- [ ] Nenhuma consulta devolve dados de outro workspace (teste com dois consumidores).
- [ ] API Key armazenada só como hash; nada sensível em log ou repositório.

## v0.6 — Confiabilidade e desempenho

- [ ] Mesma `Idempotency-Key` com mesmo conteúdo não duplica; com conteúdo diferente retorna 409.
- [ ] Duas atualizações simultâneas da mesma tarefa: uma vence, a outra recebe 409 (teste com `ExecutorService`).
- [ ] Cobertura medida (JaCoCo) com limite mínimo no CI; análise estática sem erros.
- [ ] Priorizar 10.000 tarefas medido e registrado com versão do Java, SO e parâmetros.

## v0.7 — Infraestrutura

- [x] `docker compose up` sobe API e banco do zero.
- [x] Liveness e readiness distintos (readiness depende do banco).
- [ ] Logs estruturados e métricas expostas.

## v0.8 — Integração com o Logistics

- [ ] Com `TASKMIND_API_ENABLED=false` o Logistics se comporta como hoje (suíte atual verde).
- [ ] Com a API ligada, o ranking da API é comparado ao local e as diferenças são registradas.
- [ ] API fora do ar: Logistics continua funcionando e registra a falha.

## v1.0

- [ ] Todos os critérios anteriores verdes no CI.
- [ ] README com execução do zero em menos de 10 minutos, validado em máquina limpa.
