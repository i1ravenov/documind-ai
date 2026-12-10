# Database Schema (initial, PostgreSQL 17 + pgvector 0.8)

Status: **Partially implemented.** V1–V3 (extensions, roles, identity, tenancy, audit, RLS — DM-003) live in
`documind-core/src/main/resources/db/migration` and are the source of truth for those tables; the rest of the DDL
below is still a proposal and becomes V4+ (see §5).

## 1. Conventions

- Primary keys: `uuid` generated in the application as **UUIDv7** (time-ordered → good B-tree locality). PostgreSQL 18 has `uuidv7()`; on 17 we generate in Java.
- Every tenant-scoped table has `tenant_id uuid NOT NULL`, composite FKs `(tenant_id, parent_id)` so a child can never point to another tenant's parent.
- Timestamps `timestamptz`, `created_at` default `now()`.
- Enums as `text` + `CHECK` (easier migrations than PG enums).
- JSONB for open-ended metadata only; anything queried frequently becomes a column.
- Soft delete only where business-required (`document`).

## 2. Database roles

| Role | Used by | Privileges |
|---|---|---|
| owner (`documind` locally) | Flyway (migration task / API startup in dev) | Owns schema objects. Locally the compose superuser; in AWS the RDS master user or a dedicated owner login. |
| `documind_app` | API + worker request-scoped work | DML on business tables; **NOBYPASSRLS**; `audit_event`: INSERT/SELECT only. |
| `documind_system` | Outbox relay, reconciliation sweeper, purge | **No BYPASSRLS** (amended, see ADR-0005): explicit `TO documind_system` policies and grants on `outbox_message`, `ingestion_job`, `document` (status columns), `document_chunk` (DELETE), added with those tables. Separate Hikari pool (max 2). |

Migration V2 creates `documind_app` and `documind_system` as `NOLOGIN` group roles (or keeps them if the
environment pre-created them) and grants privileges. Login and passwords are an environment concern:
locally the compose service `db-bootstrap` runs `docker/postgres/roles.sql`; tests use
`db/test-roles.sql`; in AWS the migration task sets them from Secrets Manager (DM-04x).

RLS session variables are set per transaction with `SET LOCAL` (`set_config(..., true)`) so they
cannot leak across pooled connections.

## 3. DDL

```sql
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS citext;

-- ---------- helper ----------
CREATE FUNCTION app_current_tenant() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT nullif(current_setting('app.tenant_id', true), '')::uuid $$;
CREATE FUNCTION app_current_user() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT nullif(current_setting('app.user_id', true), '')::uuid $$;

-- ---------- users & auth (global, no RLS) ----------
CREATE TABLE app_user (
  id              uuid PRIMARY KEY,
  email           citext NOT NULL UNIQUE,
  password_hash   text NOT NULL,
  display_name    text NOT NULL,
  status          text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','LOCKED','DISABLED')),
  failed_logins   int  NOT NULL DEFAULT 0,
  locked_until    timestamptz,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE refresh_token (
  id            uuid PRIMARY KEY,
  user_id       uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  token_hash    bytea NOT NULL UNIQUE,         -- SHA-256 of opaque token
  family_id     uuid NOT NULL,                 -- rotation family for reuse detection
  expires_at    timestamptz NOT NULL,
  revoked_at    timestamptz,
  replaced_by   uuid,
  created_at    timestamptz NOT NULL DEFAULT now(),
  user_agent    text, ip inet
);
CREATE INDEX ix_refresh_token_user ON refresh_token(user_id) WHERE revoked_at IS NULL;

-- ---------- tenancy ----------
CREATE TABLE tenant (
  id          uuid PRIMARY KEY,
  name        text NOT NULL,
  slug        text NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9-]{3,48}$'),
  status      text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED','DELETED')),
  plan        text NOT NULL DEFAULT 'FREE',
  created_by  uuid NOT NULL REFERENCES app_user(id),
  created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE tenant_membership (
  tenant_id   uuid NOT NULL REFERENCES tenant(id) ON DELETE CASCADE,
  user_id     uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  role        text NOT NULL CHECK (role IN ('OWNER','ADMIN','MEMBER')),
  joined_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, user_id)
);
CREATE INDEX ix_membership_user ON tenant_membership(user_id);

CREATE TABLE tenant_invitation (
  id           uuid PRIMARY KEY,
  tenant_id    uuid NOT NULL REFERENCES tenant(id) ON DELETE CASCADE,
  email        citext NOT NULL,
  role         text NOT NULL CHECK (role IN ('ADMIN','MEMBER')),
  token_hash   bytea NOT NULL UNIQUE,
  invited_by   uuid NOT NULL REFERENCES app_user(id),
  status       text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','ACCEPTED','REVOKED','EXPIRED')),
  expires_at   timestamptz NOT NULL,
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_invitation_pending ON tenant_invitation(tenant_id, email) WHERE status = 'PENDING';

-- ---------- documents ----------
CREATE TABLE document (
  id               uuid PRIMARY KEY,
  tenant_id        uuid NOT NULL REFERENCES tenant(id),
  owner_id         uuid NOT NULL REFERENCES app_user(id),
  title            text NOT NULL,
  original_name    text NOT NULL,
  mime_type        text NOT NULL CHECK (mime_type IN ('application/pdf',
                     'application/vnd.openxmlformats-officedocument.wordprocessingml.document','text/plain')),
  size_bytes       bigint NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 20971520),
  sha256           bytea NOT NULL,
  storage_key      text NOT NULL,
  visibility       text NOT NULL DEFAULT 'TENANT' CHECK (visibility IN ('TENANT','RESTRICTED')),
  status           text NOT NULL CHECK (status IN ('UPLOADED','QUEUED','PROCESSING','INDEXED','FAILED','DELETING','DELETED')),
  content_version  int  NOT NULL DEFAULT 1,
  indexed_version  int,
  failure_code     text,
  failure_message  text,
  page_count       int,
  language         text,
  chunk_count      int,
  tags             text[] NOT NULL DEFAULT '{}',
  metadata         jsonb NOT NULL DEFAULT '{}',
  created_at       timestamptz NOT NULL DEFAULT now(),
  updated_at       timestamptz NOT NULL DEFAULT now(),
  deleted_at       timestamptz,
  row_version      bigint NOT NULL DEFAULT 0,            -- JPA @Version
  UNIQUE (tenant_id, id),
  CHECK (indexed_version IS NULL OR indexed_version <= content_version)
);
CREATE INDEX ix_document_tenant_status ON document(tenant_id, status) WHERE deleted_at IS NULL;
CREATE INDEX ix_document_tenant_sha ON document(tenant_id, sha256) WHERE deleted_at IS NULL;
CREATE INDEX ix_document_tags ON document USING gin(tags);

CREATE TABLE document_grant (
  tenant_id    uuid NOT NULL,
  document_id  uuid NOT NULL,
  user_id      uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  permission   text NOT NULL DEFAULT 'READ' CHECK (permission IN ('READ','MANAGE')),
  granted_by   uuid NOT NULL REFERENCES app_user(id),
  created_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (document_id, user_id),
  FOREIGN KEY (tenant_id, document_id) REFERENCES document(tenant_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_grant_user ON document_grant(tenant_id, user_id);

-- ---------- ingestion ----------
CREATE TABLE ingestion_job (
  id             uuid PRIMARY KEY,
  tenant_id      uuid NOT NULL,
  document_id    uuid NOT NULL,
  type           text NOT NULL CHECK (type IN ('INGEST','PURGE')),
  version        int  NOT NULL,
  status         text NOT NULL CHECK (status IN ('QUEUED','RUNNING','RETRY_SCHEDULED','SUCCEEDED','FAILED','SUPERSEDED')),
  attempts       int  NOT NULL DEFAULT 0,
  lease_until    timestamptz,
  worker_id      text,
  failure_code   text,
  failure_detail text,                       -- internal, never shown verbatim to users
  stats          jsonb NOT NULL DEFAULT '{}', -- pages, chunks, tokens, durations
  created_at     timestamptz NOT NULL DEFAULT now(),
  started_at     timestamptz,
  finished_at    timestamptz,
  FOREIGN KEY (tenant_id, document_id) REFERENCES document(tenant_id, id),
  UNIQUE (document_id, type, version)
);
CREATE INDEX ix_job_sweep ON ingestion_job(status, lease_until) WHERE status IN ('QUEUED','RUNNING','RETRY_SCHEDULED');

CREATE TABLE document_chunk (
  id               uuid PRIMARY KEY,
  tenant_id        uuid NOT NULL,
  document_id      uuid NOT NULL,
  version          int  NOT NULL,
  ordinal          int  NOT NULL,
  content          text NOT NULL,
  content_tsv      tsvector GENERATED ALWAYS AS (to_tsvector('simple', content)) STORED,
  token_count      int  NOT NULL,
  page_start       int,
  page_end         int,
  heading_path     text,
  char_start       int,
  char_end         int,
  embedding        vector(1024) NOT NULL,
  embedding_model  text NOT NULL,
  metadata         jsonb NOT NULL DEFAULT '{}',
  created_at       timestamptz NOT NULL DEFAULT now(),
  FOREIGN KEY (tenant_id, document_id) REFERENCES document(tenant_id, id) ON DELETE CASCADE,
  UNIQUE (document_id, version, ordinal)
);
CREATE INDEX ix_chunk_embedding_hnsw ON document_chunk USING hnsw (embedding vector_cosine_ops)
  WITH (m = 16, ef_construction = 64);
CREATE INDEX ix_chunk_tsv ON document_chunk USING gin(content_tsv);
CREATE INDEX ix_chunk_doc_version ON document_chunk(document_id, version);
CREATE INDEX ix_chunk_tenant ON document_chunk(tenant_id);

CREATE TABLE outbox_message (
  id               uuid PRIMARY KEY,               -- also the SQS messageId attribute
  tenant_id        uuid NOT NULL,
  destination      text NOT NULL,                  -- logical queue name
  type             text NOT NULL,
  payload          jsonb NOT NULL,
  created_at       timestamptz NOT NULL DEFAULT now(),
  sent_at          timestamptz,
  attempts         int NOT NULL DEFAULT 0,
  next_attempt_at  timestamptz NOT NULL DEFAULT now(),
  last_error       text
);
CREATE INDEX ix_outbox_pending ON outbox_message(next_attempt_at) WHERE sent_at IS NULL;

-- ---------- chat ----------
CREATE TABLE chat_session (
  id          uuid PRIMARY KEY,
  tenant_id   uuid NOT NULL REFERENCES tenant(id),
  user_id     uuid NOT NULL REFERENCES app_user(id),
  title       text,
  created_at  timestamptz NOT NULL DEFAULT now(),
  updated_at  timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, id)
);
CREATE INDEX ix_session_user ON chat_session(tenant_id, user_id, updated_at DESC);

CREATE TABLE chat_message (
  id              uuid PRIMARY KEY,
  tenant_id       uuid NOT NULL,
  session_id      uuid NOT NULL,
  role            text NOT NULL CHECK (role IN ('USER','ASSISTANT','TOOL')),
  content         text NOT NULL,
  grounded        boolean,
  citations       jsonb NOT NULL DEFAULT '[]',
  retrieval_trace jsonb,                 -- chunk ids + scores (for debugging/eval)
  prompt_version  text,
  model_id        text,
  created_at      timestamptz NOT NULL DEFAULT now(),
  FOREIGN KEY (tenant_id, session_id) REFERENCES chat_session(tenant_id, id) ON DELETE CASCADE
);
CREATE INDEX ix_message_session ON chat_message(session_id, created_at);

-- ---------- agent ----------
CREATE TABLE tool_invocation (
  id            uuid PRIMARY KEY,
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  user_id       uuid NOT NULL REFERENCES app_user(id),
  message_id    uuid,
  tool_name     text NOT NULL,
  arguments     jsonb NOT NULL,          -- validated args (no secrets)
  status        text NOT NULL CHECK (status IN ('SUCCEEDED','DENIED','INVALID','FAILED')),
  latency_ms    int,
  created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE extracted_obligation (
  id            uuid PRIMARY KEY,
  tenant_id     uuid NOT NULL,
  document_id   uuid NOT NULL,
  version       int  NOT NULL,
  party         text,
  obligation    text NOT NULL,
  due_date      date,
  condition     text,
  category      text,
  citation      jsonb NOT NULL,          -- chunk id, pages, excerpt
  confidence    numeric(3,2),
  created_at    timestamptz NOT NULL DEFAULT now(),
  FOREIGN KEY (tenant_id, document_id) REFERENCES document(tenant_id, id) ON DELETE CASCADE
);

CREATE TABLE generated_report (
  id            uuid PRIMARY KEY,
  tenant_id     uuid NOT NULL REFERENCES tenant(id),
  user_id       uuid NOT NULL REFERENCES app_user(id),
  report_type   text NOT NULL,
  document_ids  uuid[] NOT NULL,
  content_md    text NOT NULL,
  citations     jsonb NOT NULL DEFAULT '[]',
  created_at    timestamptz NOT NULL DEFAULT now()
);

-- ---------- billing ----------
CREATE TABLE model_pricing (
  id                    uuid PRIMARY KEY,
  model_id              text NOT NULL,
  region                text NOT NULL,
  input_usd_per_1k      numeric(12,8) NOT NULL,
  output_usd_per_1k     numeric(12,8) NOT NULL,
  effective_from        date NOT NULL,
  source_url            text NOT NULL,
  retrieved_at          date NOT NULL,
  UNIQUE (model_id, region, effective_from)
);

CREATE TABLE ai_usage_event (
  id               uuid PRIMARY KEY,
  tenant_id        uuid NOT NULL,          -- no FK: keep usage history if tenant deleted
  user_id          uuid,
  feature          text NOT NULL,
  model_id         text NOT NULL,
  input_tokens     int NOT NULL DEFAULT 0,
  output_tokens    int NOT NULL DEFAULT 0,
  latency_ms       int NOT NULL,
  status           text NOT NULL CHECK (status IN ('SUCCESS','ERROR','THROTTLED','TIMEOUT','BLOCKED')),
  estimated_cost_usd numeric(12,8),
  pricing_id       uuid REFERENCES model_pricing(id),
  correlation_id   text,
  created_at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_usage_tenant_time ON ai_usage_event(tenant_id, created_at);
-- P2: monthly range partitioning once volume justifies it.

CREATE TABLE tenant_quota (
  tenant_id            uuid PRIMARY KEY REFERENCES tenant(id) ON DELETE CASCADE,
  monthly_budget_usd   numeric(10,2) NOT NULL DEFAULT 5.00,
  max_documents        int NOT NULL DEFAULT 100,
  max_storage_bytes    bigint NOT NULL DEFAULT 524288000
);

-- ---------- audit ----------
CREATE TABLE audit_event (
  id           uuid PRIMARY KEY,
  tenant_id    uuid,                       -- null for global events (login)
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
CREATE INDEX ix_audit_tenant_time ON audit_event(tenant_id, created_at DESC);
REVOKE UPDATE, DELETE, TRUNCATE ON audit_event FROM documind_app;

-- ---------- row level security ----------
DO $$
DECLARE t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['document','document_grant','ingestion_job','document_chunk','outbox_message',
                           'chat_session','chat_message','tool_invocation','extracted_obligation',
                           'generated_report','ai_usage_event','tenant_quota','tenant_invitation']
  LOOP
    EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
    EXECUTE format('CREATE POLICY tenant_isolation ON %I USING (tenant_id = app_current_tenant()) '
                   'WITH CHECK (tenant_id = app_current_tenant())', t);
  END LOOP;
END $$;

-- tenant: readable as the current tenant or when the current user is a member; created only as yourself
ALTER TABLE tenant ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_read ON tenant FOR SELECT
  USING (id = app_current_tenant() OR EXISTS (SELECT 1 FROM tenant_membership m
         WHERE m.tenant_id = tenant.id AND m.user_id = app_current_user()));
CREATE POLICY tenant_create ON tenant FOR INSERT WITH CHECK (created_by = app_current_user());
CREATE POLICY tenant_update ON tenant FOR UPDATE
  USING (id = app_current_tenant()) WITH CHECK (id = app_current_tenant());

-- membership: current tenant's rows (read/write) + the current user's own rows (read-only, "my tenants").
-- Writes are limited to the current tenant so a user cannot add themselves to another tenant.
ALTER TABLE tenant_membership ENABLE ROW LEVEL SECURITY;
ALTER TABLE tenant_membership FORCE ROW LEVEL SECURITY;
CREATE POLICY membership_tenant ON tenant_membership
  USING (tenant_id = app_current_tenant()) WITH CHECK (tenant_id = app_current_tenant());
CREATE POLICY membership_self_read ON tenant_membership FOR SELECT USING (user_id = app_current_user());

-- audit: readable per tenant; inserts allowed for own tenant or global (null) events
ALTER TABLE audit_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_event FORCE ROW LEVEL SECURITY;
CREATE POLICY audit_read  ON audit_event FOR SELECT USING (tenant_id = app_current_tenant());
CREATE POLICY audit_write ON audit_event FOR INSERT WITH CHECK (tenant_id IS NULL OR tenant_id = app_current_tenant());
```

## 4. Sizing and performance notes

- 1024-dim float4 vector ≈ 4 KB/chunk + text ≈ 2 KB ⇒ ~6–7 KB/chunk incl. indexes overhead (HNSW adds ~1.5–2×).
  100 documents × 50 chunks = 5,000 chunks ≈ 50–80 MB. A 20 GB gp3 volume is ample for the demo.
- `db.t4g.micro` (1 GB RAM) keeps the HNSW index in cache up to roughly 100k chunks; beyond that move to `t4g.small` or use `halfvec(1024)` (halves storage; measure recall).
- Optional later: per-tenant partial HNSW indexes for large tenants; table partitioning by `tenant_id` hash.
- `ai_usage_event`/`audit_event` grow fastest; add retention jobs (audit 1 year, usage 13 months aggregated).

## 5. Migration plan

| Migration | Contents | Milestone | Status |
|---|---|---|---|
| V1 | extensions (`vector`, `citext`) | M1 | ✅ DM-001 |
| V2 | roles, grants, RLS helper functions, users, refresh tokens | M1 | ✅ DM-003 |
| V3 | tenant, membership, invitation, audit, RLS for these | M1 | ✅ DM-003 |
| V4 | audit keyset index `(tenant_id, id DESC)` | M1 | ✅ DM-008 |
| V5 | document, grant, ingestion_job, outbox, chunk + indexes, RLS, `documind_system` policies | M2 | |
| V6 | chat session/message | M3 | |
| V7 | billing (pricing seeded via repeatable migration `R__model_pricing.sql`), quotas | M3 | |
| V8 | agent tables | M4 | |

Open points for later milestones:
- ✅ **Tenant creation (DM-006):** `TenantSessions.bind` switches the transaction's settings to the new tenant
  before inserting tenant and OWNER membership.
- ✅ **Invitation acceptance (DM-006):** token = `<tenantId>.<secret>`; the tenant part selects the RLS scope, the
  SHA-256 of the whole token must match. A forged tenant ID finds nothing.
- ✅ **Last OWNER (DM-006):** membership changes lock the `tenant` row first (`SELECT … FOR UPDATE`), so concurrent
  demotions are serialized; tested with two threads.
- Tests prove isolation for these tables in `TenantIsolationIT`; every new tenant-scoped table must be added there.
