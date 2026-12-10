-- DM-003: tenants, memberships, invitations, audit log, and their row-level security policies.
-- Every policy compares against app_current_tenant()/app_current_user(); with no context they match nothing.

-- ---------- tenancy ----------
CREATE TABLE tenant (
  id          uuid PRIMARY KEY,
  name        text NOT NULL,
  slug        text NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9-]{3,48}$'),
  status      text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELETED')),
  plan        text NOT NULL DEFAULT 'FREE',
  created_by  uuid NOT NULL REFERENCES app_user (id),
  created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE tenant_membership (
  tenant_id   uuid NOT NULL REFERENCES tenant (id) ON DELETE CASCADE,
  user_id     uuid NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
  role        text NOT NULL CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER')),
  joined_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, user_id)
);
CREATE INDEX ix_membership_user ON tenant_membership (user_id);

CREATE TABLE tenant_invitation (
  id           uuid PRIMARY KEY,
  tenant_id    uuid NOT NULL REFERENCES tenant (id) ON DELETE CASCADE,
  email        citext NOT NULL,
  role         text NOT NULL CHECK (role IN ('ADMIN', 'MEMBER')),
  token_hash   bytea NOT NULL UNIQUE,
  invited_by   uuid NOT NULL REFERENCES app_user (id),
  status       text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED')),
  expires_at   timestamptz NOT NULL,
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_invitation_pending ON tenant_invitation (tenant_id, email) WHERE status = 'PENDING';

-- ---------- audit (append-only for the application) ----------
CREATE TABLE audit_event (
  id           uuid PRIMARY KEY,
  tenant_id    uuid,                       -- NULL for global events (registration, login)
  actor_id     uuid,
  action       text NOT NULL,              -- e.g. DOCUMENT_DELETED
  target_type  text,
  target_id    uuid,
  details      jsonb NOT NULL DEFAULT '{}',
  ip           inet,
  user_agent   text,
  trace_id     text,
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_audit_tenant_time ON audit_event (tenant_id, created_at DESC);

-- ---------- privileges ----------
GRANT SELECT, INSERT, UPDATE ON tenant TO documind_app;            -- tenants are never hard-deleted by the app
GRANT SELECT, INSERT, UPDATE, DELETE ON tenant_membership, tenant_invitation TO documind_app;
GRANT SELECT, INSERT ON audit_event TO documind_app;               -- no UPDATE/DELETE/TRUNCATE: append-only

-- ---------- row level security ----------
-- FORCE also applies the policies to the table owner (superusers still bypass; the app never is one).

-- tenant: readable when it is the current tenant or the current user is a member ("my tenants");
-- creatable only as yourself; changeable only as the current tenant.
ALTER TABLE tenant ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_read ON tenant FOR SELECT
  USING (id = app_current_tenant()
         OR EXISTS (SELECT 1 FROM tenant_membership m
                    WHERE m.tenant_id = tenant.id AND m.user_id = app_current_user()));
CREATE POLICY tenant_create ON tenant FOR INSERT WITH CHECK (created_by = app_current_user());
CREATE POLICY tenant_update ON tenant FOR UPDATE
  USING (id = app_current_tenant()) WITH CHECK (id = app_current_tenant());

-- membership: the current tenant's rows, plus the current user's own rows read-only (to list "my tenants").
-- Writes only within the current tenant, so a user cannot add themselves to another tenant.
ALTER TABLE tenant_membership ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant_membership FORCE ROW LEVEL SECURITY;
CREATE POLICY membership_tenant ON tenant_membership
  USING (tenant_id = app_current_tenant()) WITH CHECK (tenant_id = app_current_tenant());
CREATE POLICY membership_self_read ON tenant_membership FOR SELECT
  USING (user_id = app_current_user());

ALTER TABLE tenant_invitation ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant_invitation FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tenant_invitation
  USING (tenant_id = app_current_tenant()) WITH CHECK (tenant_id = app_current_tenant());

-- audit: readable per tenant; inserts for the current tenant or global (NULL) events.
ALTER TABLE audit_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_event FORCE ROW LEVEL SECURITY;
CREATE POLICY audit_read ON audit_event FOR SELECT USING (tenant_id = app_current_tenant());
CREATE POLICY audit_write ON audit_event FOR INSERT
  WITH CHECK (tenant_id IS NULL OR tenant_id = app_current_tenant());
