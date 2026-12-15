-- Baldes do limite de requisições compartilhados entre instâncias (taskmind.rate-limit.store=database).
-- UNLOGGED: é estado descartável; num crash do banco os baldes voltam cheios, o que só afrouxa o limite por segundos.
CREATE UNLOGGED TABLE rate_limit_buckets (
    client_key VARCHAR(300)     PRIMARY KEY,
    tokens     DOUBLE PRECISION NOT NULL,
    updated_at TIMESTAMPTZ      NOT NULL
);

CREATE INDEX rate_limit_buckets_updated_idx ON rate_limit_buckets (updated_at);

-- as rotas antigas rodam com a organização legada em vigor, isto é, com o papel taskmind_tenant
GRANT SELECT, INSERT, UPDATE, DELETE ON rate_limit_buckets TO taskmind_tenant;
