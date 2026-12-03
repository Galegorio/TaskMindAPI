-- Tarefas e dependências.
--
-- As regras do domínio (Task, StoredTask) se repetem aqui como restrições: o domínio valida primeiro e dá a
-- mensagem; o banco é a última linha de defesa, inclusive contra escritas concorrentes de várias instâncias.

CREATE TABLE tasks (
    id                 INTEGER       PRIMARY KEY,
    -- ordem de cadastro, exigida pelo contrato do repositório (listagens "na ordem de cadastro")
    registration_order BIGINT        GENERATED ALWAYS AS IDENTITY UNIQUE,
    title              VARCHAR(200)  NOT NULL,
    priority           INTEGER       NOT NULL,
    status             VARCHAR(20)   NOT NULL,
    description        VARCHAR(2000),
    created_at         TIMESTAMPTZ   NOT NULL,
    updated_at         TIMESTAMPTZ   NOT NULL,
    due_at             TIMESTAMPTZ,
    completed_at       TIMESTAMPTZ,
    -- controle otimista (@Version): duas edições simultâneas da mesma tarefa não se sobrescrevem em silêncio
    version            BIGINT        NOT NULL DEFAULT 0,

    CONSTRAINT tasks_title_not_blank   CHECK (length(btrim(title)) > 0),
    CONSTRAINT tasks_priority_range    CHECK (priority BETWEEN 1 AND 5),
    -- BLOCKED é derivado das dependências e nunca é gravado
    CONSTRAINT tasks_status_valid      CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT tasks_completed_at      CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL)),
    CONSTRAINT tasks_updated_after     CHECK (updated_at >= created_at)
);

-- "A depende de B": uma linha (task_id = A, depends_on_id = B). position guarda a ordem em que foram declaradas.
CREATE TABLE task_dependencies (
    task_id       INTEGER NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    position      INTEGER NOT NULL,
    -- RESTRICT: não se exclui uma tarefa de que outras dependem (o serviço responde 409 antes de chegar aqui)
    depends_on_id INTEGER NOT NULL REFERENCES tasks (id) ON DELETE RESTRICT,

    PRIMARY KEY (task_id, position),
    CONSTRAINT task_dependencies_not_self CHECK (task_id <> depends_on_id),
    -- adiável: ao remover uma dependência do meio da lista, o Hibernate renumera as posições seguintes, e a
    -- unicidade só precisa valer no fim da transação
    CONSTRAINT task_dependencies_unique UNIQUE (task_id, depends_on_id) DEFERRABLE INITIALLY DEFERRED
);

-- "quem depende desta tarefa?": exclusão, reabertura e o fechamento do grafo para detectar ciclos
CREATE INDEX task_dependencies_depends_on_idx ON task_dependencies (depends_on_id);

-- filas (pendentes, urgentes, atrasadas): só tarefas abertas, na ordem de cadastro
CREATE INDEX tasks_open_idx ON tasks (registration_order) WHERE status IN ('PENDING', 'IN_PROGRESS');

-- conferência de dependências concluídas (bloqueio)
CREATE INDEX tasks_completed_idx ON tasks (id) WHERE status = 'COMPLETED';
