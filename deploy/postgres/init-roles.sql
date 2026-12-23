-- Database role initialization for LedgerFlow
-- Executed by Postgres entrypoint on first boot.
-- POSTGRES_USER is ledgerflow_migrate (superuser / owner of migrations).

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ledgerflow_app') THEN
        CREATE ROLE ledgerflow_app WITH LOGIN PASSWORD 'ledgerflow_app_dev_pw';
    END IF;
END
$$;

REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO ledgerflow_app;
GRANT CREATE ON SCHEMA public TO ledgerflow_migrate;
