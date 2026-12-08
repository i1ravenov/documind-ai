# ADR-0005: Tenant isolation — path-scoped tenant, membership check, PostgreSQL RLS

- Status: Proposed
- Date: 2026-12-08

## Context
Cross-tenant data exposure is the highest-impact risk. Application-level filtering alone is one forgotten `WHERE` away from a leak.

## Decision
Shared schema, `tenant_id` on every tenant-scoped row, plus:
1. Tenant selected by URL path; membership validated on every request; roles loaded from DB (not JWT).
2. `TenantContext` via `ScopedValue`, set only by the access filter.
3. `SET LOCAL app.tenant_id / app.user_id` at transaction start; RLS policies with `FORCE ROW LEVEL SECURITY`; application role without `BYPASSRLS`.
4. Composite foreign keys `(tenant_id, parent_id)`.
5. Separate `documind_system` role (BYPASSRLS, minimal grants) for outbox relay/sweeper only.
6. S3 keys derived server-side under `tenants/{tenantId}/`.

## Alternatives considered
- Schema-per-tenant / database-per-tenant: stronger isolation, but migrations and pgvector indexes per tenant are costly and over-engineered for a demo.
- Tenant in JWT claim: stale after membership changes; needs token re-issue for tenant switching.

## Consequences
+ Defense in depth; DB enforces isolation even with application bugs.
− Every DB access must occur inside a transaction with context; background jobs need explicit context; slight per-query overhead; RLS must be covered by tests.
