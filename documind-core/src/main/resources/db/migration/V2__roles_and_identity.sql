-- DM-003: database roles, RLS helper functions, global identity tables (users, refresh tokens).
-- Runs as the schema owner (Flyway user). See docs/architecture/database-schema.md §2 and ADR-0005.

-- ---------- roles ----------
-- Group roles without LOGIN and without passwords: each environment enables login and sets the password
-- itself (local: docker/postgres/roles.sql; AWS: from Secrets Manager). If the environment already
-- created them (e.g. because the migration user lacks CREATEROLE), they are left as they are.
DO $$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'documind_app') THEN
    CREATE ROLE documind_app NOLOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;
  END IF;
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'documind_system') THEN
    CREATE ROLE documind_system NOLOGIN NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;
  END IF;
END $$;

GRANT USAGE ON SCHEMA public TO documind_app, documind_system;

-- ---------- RLS helpers ----------
-- Values are set per transaction with set_config(..., true) by TenantAwareJpaTransactionManager.
-- Unset or empty => NULL => tenant-scoped policies match no rows (fail closed).
CREATE FUNCTION app_current_tenant() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT nullif(current_setting('app.tenant_id', true), '')::uuid $$;

CREATE FUNCTION app_current_user() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT nullif(current_setting('app.user_id', true), '')::uuid $$;

-- ---------- users & auth (global, no RLS: login looks users up before any tenant is known) ----------
CREATE TABLE app_user (
  id              uuid PRIMARY KEY,
  email           citext NOT NULL UNIQUE,
  password_hash   text NOT NULL,
  display_name    text NOT NULL,
  status          text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'LOCKED', 'DISABLED')),
  failed_logins   int  NOT NULL DEFAULT 0,
  locked_until    timestamptz,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE refresh_token (
  id            uuid PRIMARY KEY,
  user_id       uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
  token_hash    bytea NOT NULL UNIQUE,         -- SHA-256 of the opaque token; the token itself is never stored
  family_id     uuid NOT NULL,                 -- rotation family for reuse detection
  expires_at    timestamptz NOT NULL,
  revoked_at    timestamptz,
  replaced_by   uuid,
  created_at    timestamptz NOT NULL DEFAULT now(),
  user_agent    text,
  ip            inet
);
CREATE INDEX ix_refresh_token_user ON refresh_token (user_id) WHERE revoked_at IS NULL;
CREATE INDEX ix_refresh_token_family ON refresh_token (family_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON app_user, refresh_token TO documind_app;
