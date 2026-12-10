-- Local only (compose service "db-bootstrap"): makes the application roles able to log in.
-- The Flyway migration V2 creates the same roles without LOGIN and grants their privileges; this script
-- may run before or after it. Idempotent.
--   psql -v ON_ERROR_STOP=1 -v app_password=... -v system_password=... -f roles.sql
SELECT 'CREATE ROLE documind_app'
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'documind_app') \gexec
SELECT 'CREATE ROLE documind_system'
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'documind_system') \gexec

-- The application must never be able to skip row-level security.
ALTER ROLE documind_app WITH LOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE PASSWORD :'app_password';
ALTER ROLE documind_system WITH LOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE PASSWORD :'system_password';
