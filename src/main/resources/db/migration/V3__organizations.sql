-- Organizações (multi-tenant), vínculos de usuários e identidade pública das tarefas, para o /api/v1.
--
-- Toda tarefa pertence a uma organização. As que já existiam, e as criadas pelas rotas antigas (/api), ficam na
-- organização "legacy", de id fixo. No /api/v1 a tarefa é identificada por um UUID gerado pelo servidor
-- (task_identities.public_id); o id inteiro continua sendo a chave interna e não aparece no v1.

CREATE TABLE organizations (
    id         UUID          PRIMARY KEY,
    slug       VARCHAR(63)   NOT NULL UNIQUE,
    name       VARCHAR(200)  NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL,
    -- "sub" do token de quem criou ("system" para a organização legada)
    created_by VARCHAR(255)  NOT NULL,

    CONSTRAINT organizations_slug_format CHECK (slug ~ '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'),
    CONSTRAINT organizations_name_not_blank CHECK (length(btrim(name)) > 0)
);

INSERT INTO organizations (id, slug, name, created_at, created_by)
VALUES ('00000000-0000-0000-0000-000000000000', 'legacy', 'Rotas antigas (/api)', now(), 'system');

-- Quem pertence a cada organização e com que papel. "subject" é o "sub" do token (usuário ou conta de serviço).
CREATE TABLE memberships (
    organization_id UUID          NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    subject         VARCHAR(255)  NOT NULL,
    role            VARCHAR(20)   NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL,
    created_by      VARCHAR(255)  NOT NULL,

    PRIMARY KEY (organization_id, subject),
    CONSTRAINT memberships_role_valid
        CHECK (role IN ('OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'COURIER', 'VIEWER'))
);

-- "de quais organizações este usuário participa?"
CREATE INDEX memberships_subject_idx ON memberships (subject);

-- Identidade de cada tarefa, que sobrevive à exclusão: o histórico de uma tarefa apagada continua ligado ao UUID e
-- à organização originais. Um id interno pertence a uma única organização para sempre.
CREATE TABLE task_identities (
    task_id         INTEGER      PRIMARY KEY,
    organization_id UUID         NOT NULL REFERENCES organizations (id),
    public_id       UUID         NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),

    -- alvo da chave estrangeira composta de tasks: a tarefa e a identidade estão na mesma organização
    CONSTRAINT task_identities_org_unique UNIQUE (task_id, organization_id)
);

INSERT INTO task_identities (task_id, organization_id)
SELECT id, '00000000-0000-0000-0000-000000000000'::uuid FROM tasks
UNION
SELECT task_id, '00000000-0000-0000-0000-000000000000'::uuid FROM task_history;

-- Ids internos das tarefas criadas pelo /api/v1. Começam alto para não disputar com os ids escolhidos pelos clientes
-- das rotas antigas; se ainda assim um estiver ocupado, o servidor pega o próximo.
CREATE SEQUENCE task_internal_id_seq AS INTEGER START WITH 1000000000 MAXVALUE 2147483647;

ALTER TABLE tasks
    ADD COLUMN organization_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    -- identificador do cliente (sistema de origem), único na organização; só no /api/v1
    ADD COLUMN external_id     VARCHAR(100);
ALTER TABLE tasks ALTER COLUMN organization_id DROP DEFAULT;
ALTER TABLE tasks
    ADD CONSTRAINT tasks_identity_fk
        FOREIGN KEY (id, organization_id) REFERENCES task_identities (task_id, organization_id),
    ADD CONSTRAINT tasks_external_id_unique UNIQUE (organization_id, external_id),
    ADD CONSTRAINT tasks_external_id_not_blank CHECK (external_id IS NULL OR length(btrim(external_id)) > 0);

-- Listagens e filas são sempre de uma organização
DROP INDEX tasks_open_idx;
CREATE INDEX tasks_open_idx ON tasks (organization_id, registration_order) WHERE status IN ('PENDING', 'IN_PROGRESS');
CREATE INDEX tasks_org_order_idx ON tasks (organization_id, registration_order);

-- Histórico: de que organização e quem fez (o "sub" do token; nulo nas rotas antigas, que não têm usuário)
ALTER TABLE task_history
    ADD COLUMN organization_id UUID NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    ADD COLUMN actor           VARCHAR(255);
ALTER TABLE task_history ALTER COLUMN organization_id DROP DEFAULT;
ALTER TABLE task_history
    ADD CONSTRAINT task_history_identity_fk
        FOREIGN KEY (task_id, organization_id) REFERENCES task_identities (task_id, organization_id);
DROP INDEX task_history_task_idx;
CREATE INDEX task_history_task_idx ON task_history (organization_id, task_id, id);
