-- Isolamento por organização também no banco (Row-Level Security), além dos filtros das consultas.
--
-- Com uma organização em vigor (TenantContext), a aplicação troca o papel da conexão para taskmind_tenant e grava a
-- organização em taskmind.organization (ver TenantAwareDataSource). Esse papel não é dono das tabelas, então as
-- políticas abaixo valem para ele: uma consulta que esqueça o filtro de organização só enxerga a organização em
-- vigor, e uma escrita com a organização errada é recusada. Sem organização em vigor (migrações, organizações e
-- membros, limpeza), a conexão volta ao usuário de login, dono das tabelas, para quem as políticas não se aplicam.
--
-- Criar o papel exige CREATEROLE (o usuário do docker compose e dos testes é superusuário).

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'taskmind_tenant') THEN
        CREATE ROLE taskmind_tenant NOLOGIN;
    END IF;
END
$$;

GRANT taskmind_tenant TO CURRENT_USER;
GRANT USAGE ON SCHEMA public TO taskmind_tenant;
GRANT SELECT, INSERT, UPDATE, DELETE ON tasks, task_dependencies, task_history, task_identities TO taskmind_tenant;
GRANT SELECT ON organizations, memberships TO taskmind_tenant;
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA public TO taskmind_tenant;

ALTER TABLE tasks ENABLE ROW LEVEL SECURITY;
ALTER TABLE task_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE task_identities ENABLE ROW LEVEL SECURITY;
ALTER TABLE task_dependencies ENABLE ROW LEVEL SECURITY;

-- organização em vigor; vazia ou ausente vira NULL, e NULL não é igual a nada: sem organização, nenhuma linha
CREATE POLICY tasks_tenant ON tasks
    USING (organization_id = NULLIF(current_setting('taskmind.organization', true), '')::uuid)
    WITH CHECK (organization_id = NULLIF(current_setting('taskmind.organization', true), '')::uuid);

CREATE POLICY task_history_tenant ON task_history
    USING (organization_id = NULLIF(current_setting('taskmind.organization', true), '')::uuid)
    WITH CHECK (organization_id = NULLIF(current_setting('taskmind.organization', true), '')::uuid);

CREATE POLICY task_identities_tenant ON task_identities
    USING (organization_id = NULLIF(current_setting('taskmind.organization', true), '')::uuid)
    WITH CHECK (organization_id = NULLIF(current_setting('taskmind.organization', true), '')::uuid);

-- dependências não têm a coluna: valem as das duas tarefas (a consulta em tasks já passa pela política dela)
CREATE POLICY task_dependencies_tenant ON task_dependencies
    USING (EXISTS (SELECT 1 FROM tasks t WHERE t.id = task_dependencies.task_id))
    WITH CHECK (EXISTS (SELECT 1 FROM tasks t WHERE t.id = task_dependencies.task_id)
        AND EXISTS (SELECT 1 FROM tasks d WHERE d.id = task_dependencies.depends_on_id));
