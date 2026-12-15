# TaskMind API

[![API - CI](https://github.com/Galegorio/TaskMindAPI/actions/workflows/api.yml/badge.svg)](https://github.com/Galegorio/TaskMindAPI/actions/workflows/api.yml)
![Java 17](https://img.shields.io/badge/Java-17-blue)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-brightgreen)
[![Licença MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-lightgrey)](LICENSE)

**Uma API REST para gerenciamento de tarefas, desenvolvida com Java 17 e Spring Boot 4.**

O TaskMind API é um projeto focado na construção de uma API backend para gerenciamento e consulta de tarefas. Seu objetivo é aplicar conceitos de desenvolvimento de software, arquitetura em camadas, encapsulamento das regras de negócio, validação de dados e testes automatizados.

O projeto prioriza uma separação clara de responsabilidades, mantendo as regras de negócio independentes do framework utilizado.

---

## Funcionalidades

- **CRUD de tarefas:** criação, consulta, edição parcial (`PATCH`) e remoção, com título, descrição, prioridade (1 a 5) e prazo opcional.
- **Ciclo de vida:** estados `PENDING`, `IN_PROGRESS`, `COMPLETED` e `CANCELLED`, com transições validadas no domínio; `createdAt`, `updatedAt` e `completedAt` são mantidos pela API.
- **Dependências:** uma tarefa pode depender de outras; autodependência, duplicatas e ciclos são rejeitados (o erro de ciclo traz o caminho). Tarefas com dependência pendente ficam bloqueadas (`blocked`).
- **Filas:** `/tasks/pending` (abertas e desbloqueadas, com estratégia escolhida), `/tasks/urgent` (prazo dentro da janela de urgência) e `/tasks/overdue` (prazo vencido).
- **Priorização sem persistência:** `POST /prioritization/rank` ordena uma lista recebida com as estratégias `BASIC`, `DEADLINE` ou `CONTEXTUAL`; é o ponto de integração do TaskMind Logistics.
- **Resultados reproduzíveis:** as consultas que dependem do tempo aceitam `now` (ISO-8601); sem ele, vale o relógio da aplicação.
- **Erros padronizados:** todo erro, inclusive JSON malformado, rota inexistente e falha interna, sai com `error`, `code` e `message`, mais os campos próprios de cada caso (ex.: `taskId`, `reason`, `allowed`, `cycle`).
- **Documentação interativa:** OpenAPI e Swagger UI fora de produção.
- **Persistência:** PostgreSQL com migrações Flyway, controle otimista de versão e regras entre tarefas protegidas contra concorrência mesmo com várias instâncias.
- **Operação:** Actuator (liveness e readiness, que inclui o banco), perfis `dev` e `prod`, imagem Docker sem root e `docker compose` com API e banco.

## Tecnologias

| Tecnologia | Aplicação |
|---|---|
| Java 17 | Linguagem principal |
| Spring Boot 4 | Framework backend |
| Maven | Gerenciamento de dependências e build |
| Spring Web | Construção da API REST |
| Bean Validation | Validação de entradas |
| springdoc-openapi | Documento OpenAPI e Swagger UI |
| Spring Data JPA / PostgreSQL 16 | Persistência |
| Flyway | Migrações versionadas do esquema |
| Spring Boot Actuator | Saúde (liveness/readiness) |
| JUnit 5 / MockMvc / Testcontainers | Testes automatizados, com PostgreSQL real |
| Checkstyle / SpotBugs / JaCoCo | Estilo, análise de bugs e cobertura mínima no build |
| Docker / Compose / GitHub Actions | Imagem, ambiente local e integração contínua |

## Arquitetura

O projeto utiliza uma organização em camadas para separar responsabilidades e facilitar a manutenção.

```text
src/main/java/com/taskmind/api/
├── domain/                     regras puras, sem Spring
│   ├── Task
│   ├── enums/                  TaskStatus (transições)
│   ├── dependency/             DependencyGraph (validação e ciclos)
│   ├── exception/              DomainException e subclasses (code, kind, details)
│   └── prioritization/         PrioritizationStrategy, Basic/Deadline/Contextual, Urgency
├── repository/                 TaskRepository (contrato), StoredTask, InMemoryTaskRepository (só testes)
├── persistence/                TaskEntity, JpaTaskRepository (PostgreSQL)
├── service/                    TaskService, TaskChanges, TaskView, DependencyInfo
├── web/                        controllers, DTOs de entrada/saída, ApiExceptionHandler
├── config/                     OpenApiConfig, JacksonConfig
└── TaskMindApiApplication      inicialização e o bean Clock
```

O esquema do banco fica em `src/main/resources/db/migration` (Flyway). Os testes (`src/test`) seguem os mesmos
pacotes. `TaskRepositoryContractTest` é um teste de contrato abstrato: a implementação JPA e a em memória passam
pelos mesmos casos.

### Separação de responsabilidades

- **Domain:** modelos, transições de estado, grafo de dependências, estratégias de priorização e exceções de negócio. Não depende do Spring.
- **Repository / Persistence:** o serviço depende da interface `TaskRepository`; `JpaTaskRepository` a implementa sobre PostgreSQL, com consultas específicas e indexadas (abertas, dependentes, fechamento do grafo) em vez de varrer todas as tarefas.
- **Service:** casos de uso (criar, editar, transicionar, dependências, filas). Lê o tempo de um `Clock` injetado.
- **Web:** endpoints REST, validação das entradas (Bean Validation), DTOs e tradução das exceções em códigos HTTP.

## Regra de priorização

Uma das regras centrais do projeto é a construção da fila de tarefas pendentes.

A consulta considera somente tarefas abertas e desbloqueadas e, na estratégia padrão (`BASIC`), as organiza por prioridade decrescente.

Em caso de empate, a ordem original de cadastro é preservada.

**Exemplo:**

| ID | Tarefa | Prioridade | Concluída |
|---|---|---:|---|
| 102 | Enviar currículo | 5 | Não |
| 101 | Estudar Python | 3 | Não |
| 103 | Revisar código | 5 | Não |
| 104 | Ler documentação | 2 | Sim |

Resultado da consulta de pendências:

```json
[102, 103, 101]
```

A tarefa 104 não aparece porque já foi concluída.

**Complexidade:** O(n log n) em tempo e O(n) em espaço para a ordenação.

## Executando o projeto

### Pré-requisitos

- JDK 17 ou superior. O Maven não precisa estar instalado: o projeto traz o Maven Wrapper (`./mvnw`; no Windows, `mvnw.cmd`).
- Docker em execução: os testes e o ambiente de desenvolvimento sobem o PostgreSQL em container. A API exige PostgreSQL; não há modo em memória.

```bash
java -version
```

### Clonando o repositório

```bash
git clone https://github.com/Galegorio/TaskMindAPI.git
cd TaskMindAPI
```

### Executando os testes

```bash
./mvnw test      # só os testes (o Testcontainers sobe um PostgreSQL descartável)
./mvnw verify    # o mesmo que o CI: Checkstyle + testes + cobertura mínima + SpotBugs
```

### Iniciando a aplicação

```bash
./mvnw spring-boot:test-run   # com um PostgreSQL descartável (Testcontainers), sem configurar nada
```

Para dados que sobrevivem entre execuções, use o banco do compose e o perfil `dev`:

```bash
docker compose up -d db
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

Por padrão, a API estará disponível em `http://localhost:8080`, com a documentação interativa em
`http://localhost:8080/swagger-ui.html`.

### Gerando o JAR

```bash
./mvnw package
DB_URL=jdbc:postgresql://localhost:5432/taskmind DB_USERNAME=taskmind DB_PASSWORD=taskmind \
  java -jar target/taskmind-api-0.1.0-SNAPSHOT.jar
```

### Docker Compose (API + banco + Keycloak)

```bash
cp .env.example .env   # preencha DB_PASSWORD, DB_APP_PASSWORD, KEYCLOAK_ADMIN_PASSWORD e LOGISTICS_CLIENT_SECRET
docker compose up -d --build
```

O compose não sobe sem as senhas do `.env` (não há senha padrão). O Keycloak (provedor de identidade do `/api/v1`)
fica em `http://localhost:8180`, em modo de desenvolvimento.

Variáveis de ambiente e perfis estão em [docs/EXECUCAO.md](docs/EXECUCAO.md).

### Alterando a porta

A aplicação permite configurar a porta por meio da variável de ambiente `PORT`.

**Windows (CMD):**

```cmd
set PORT=9090
mvnw.cmd spring-boot:test-run
```

**Linux / macOS:**

```bash
export PORT=9090
./mvnw spring-boot:test-run
```

## Exemplo de utilização

Criando uma tarefa:

```bash
curl -X POST http://localhost:8080/api/tasks \
  -H "Content-Type: application/json" \
  -d '{"id":102,"title":"Enviar currículo","priority":5}'
```

Consultando as tarefas pendentes:

```bash
curl http://localhost:8080/api/tasks/pending
```

Para consultar todos os endpoints, parâmetros, códigos HTTP e formatos de erro, acesse a [documentação da API v1](docs/API_V1.md) (autenticada, por organização) e a [das rotas antigas](docs/API.md) (obsoletas). Segurança: [SECURITY.md](SECURITY.md).

## Decisões de engenharia

Algumas decisões foram tomadas para priorizar simplicidade, previsibilidade e facilidade de manutenção.

- **Regras de negócio independentes:** a lógica de priorização é implementada no domínio, permitindo testes sem inicializar o Spring.
- **Ordenação estável:** o algoritmo preserva a ordem de cadastro em tarefas com prioridades iguais.
- **Repositório por interface:** o serviço só conhece `TaskRepository`; o contrato é coberto por um teste abstrato que a implementação PostgreSQL e a em memória (de referência) cumprem.
- **Banco como fonte da verdade:** esquema só por migrações Flyway (`ddl-auto=validate`), constraints como última defesa, `@Version` contra edições simultâneas e advisory lock do PostgreSQL para regras que envolvem várias tarefas (ciclos, conclusão e reabertura, exclusão), valendo entre instâncias.
- **Estratégias de priorização:** cada consumidor escolhe a ordem (`BASIC`, `DEADLINE`, `CONTEXTUAL`) sem alterar o núcleo.
- **Tempo injetável:** um único bean `Clock` é a fonte de tempo; os testes fixam o relógio.
- **Tratamento consistente de erros:** toda exceção de negócio estende `DomainException`, que define o `code` e o tipo (`404` não encontrado, `409` conflito, `422` regra violada). Entrada que não pode ser interpretada (JSON malformado, tipo errado, instante inválido) recebe `400`; entrada bem formada que viola uma regra, `422`. Falhas inesperadas viram `500` sem expor detalhes.
- **Qualidade automatizada:** Checkstyle, SpotBugs e cobertura mínima (95% das linhas, 90% dos ramos) quebram o build; o CI roda o `verify` e constrói a imagem Docker.
- **Versionamento `0.x`:** o contrato ainda pode mudar até o `/api/v1` ser congelado (ver [ROADMAP](docs/ROADMAP.md)).

## Testes

O projeto possui testes automatizados distribuídos entre as principais camadas:

- Testes de domínio (transições, dependências, estratégias, exceções).
- Testes de repositório (teste de contrato, também contra PostgreSQL) e de serviço, com relógio fixo.
- Testes de concorrência com várias threads e transações reais contra o PostgreSQL.
- Testes dos endpoints utilizando MockMvc, com a aplicação inteira e o banco em Testcontainers; cada teste começa com o banco limpo.

A execução pode ser realizada com `./mvnw test`; o relatório de cobertura fica em `target/site/jacoco/index.html` após o `./mvnw verify`.

## Limitações atuais

- As rotas antigas (`/api/...`) seguem sem autenticação, numa organização à parte, até serem desligadas
  (`LEGACY_API_ENABLED=false`); nelas os IDs ainda são escolhidos pelo cliente.
- Ainda não há workspaces dentro de uma organização.
- O limite de requisições é por instância (com várias instâncias, use também o do gateway).

## Projeto relacionado

O TaskMind faz parte de um conjunto de projetos voltados ao desenvolvimento de soluções backend.

- **TaskMind Logistics:** projeto independente desenvolvido em Python, com foco em gerenciamento e distribuição de entregas, algoritmos de grafos e otimização logística.

[Conheça o TaskMind Logistics](https://github.com/Galegorio/TaskMindLogistics)

---

**Desenvolvido por [Galegorio](https://github.com/Galegorio).**

Projeto desenvolvido para estudo, prática e aplicação de conceitos de Engenharia de Software e desenvolvimento backend.
