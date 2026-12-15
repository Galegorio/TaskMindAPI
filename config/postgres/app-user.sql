-- Login da API (idempotente: roda a cada `docker compose up`, pelo serviço db-init, como dono do banco).
-- Variáveis do psql: app_user e app_password. A senha nunca fica em arquivo do repositório.
\set ON_ERROR_STOP on

SELECT 'CREATE ROLE taskmind_application NOLOGIN'
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'taskmind_application') \gexec

SELECT format('CREATE ROLE %I LOGIN', :'app_user')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'app_user') \gexec

-- sempre: a senha acompanha o .env, e o login nunca ganha poderes de administrador
SELECT format('ALTER ROLE %I WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',
              :'app_user', :'app_password') \gexec

SELECT format('GRANT taskmind_application TO %I', :'app_user') \gexec
