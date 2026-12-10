-- Testcontainers init script: the login-enabled roles an environment provides before Flyway runs
-- (locally docker/postgres/roles.sql does the same). Migration V2 then only grants privileges.
CREATE ROLE documind_app LOGIN PASSWORD 'documind_app' NOSUPERUSER NOBYPASSRLS;
CREATE ROLE documind_system LOGIN PASSWORD 'documind_system' NOSUPERUSER NOBYPASSRLS;
