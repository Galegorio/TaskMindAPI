-- Histórico das tarefas, gravado na mesma transação de cada mudança.
--
-- Sem chave estrangeira de propósito: o histórico sobrevive à exclusão da tarefa. Textos livres (título e descrição)
-- não têm os valores guardados, só o fato de terem mudado: o que o usuário apagou não deve continuar aqui.
CREATE TABLE task_history (
    id        BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_id   INTEGER     NOT NULL,
    at        TIMESTAMPTZ NOT NULL,
    type      VARCHAR(20) NOT NULL,
    field     VARCHAR(20),
    old_value TEXT,
    new_value TEXT,

    CONSTRAINT task_history_type_valid CHECK (type IN ('CREATED', 'CHANGED', 'DELETED'))
);

CREATE INDEX task_history_task_idx ON task_history (task_id, id);
