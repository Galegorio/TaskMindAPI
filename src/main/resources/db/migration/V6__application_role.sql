-- Papel da aplicação, separado do dono das tabelas (o usuário das migrações).
--
-- A API se conecta com um login membro de taskmind_application: lê e escreve dados, mas não cria nem altera
-- tabelas, não é dono de nada (as políticas de Row-Level Security valem sempre para ele, também fora de uma
-- organização, quando não enxerga nenhuma tarefa) e não é superusuário. O login é criado fora das migrações, com a
-- senha de DB_APP_PASSWORD (no docker compose, pelo serviço db-init; ver config/postgres/app-user.sql).

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'taskmind_application') THEN
        CREATE ROLE taskmind_application NOLOGIN;
    END IF;
END
$$;

GRANT USAGE ON SCHEMA public TO taskmind_application;
GRANT SELECT, INSERT, UPDATE, DELETE
    ON organizations, memberships, tasks, task_dependencies, task_history, task_identities, rate_limit_buckets
    TO taskmind_application;
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA public TO taskmind_application;
-- para trocar para o papel da organização em vigor (TenantAwareDataSource)
GRANT taskmind_tenant TO taskmind_application;

-- tabelas e sequências criadas pelas próximas migrações já nascem acessíveis à aplicação
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO taskmind_application;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO taskmind_application;
