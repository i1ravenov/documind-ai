# Prioritized Implementation Backlog

Status: **Proposed**. Format mirrors GitHub issues so they can be created with `gh issue create`.
Priority: **P0** = required for Definition of Done, **P1** = strongly expected, **P2** = nice to have.
Estimate in ideal engineering days (d). `→` = depends on.

## M1 — Foundation

### DM-001 · Project skeleton & dependency compatibility spike — P0 · 1d · ✅ Done 2026-12-08 (results: tech-stack-compatibility.md §0)
Multi-module Maven (`documind-common`, `-core`, `-api`, `-worker`, `-eval`), Maven Wrapper, Java 25 toolchain, Boot 4.1.x parent, Spring AI 2.0.x BOM, Spring Cloud AWS 4.x BOM, Spotless/formatter, `.editorconfig`.
- AC: `./mvnw verify` passes on JDK 25; both apps start with `/actuator/health` UP.
- AC: Every planned dependency (Tika, Resilience4j, Bucket4j, Flyway PG, Testcontainers 2, springdoc) resolved and exercised by a smoke test; incompatibilities recorded in `tech-stack-compatibility.md`.
- AC: Versions pinned; dependency-update tooling (Dependabot) configured.

### DM-002 · Local environment (Docker Compose) — P0 · 0.5d · → DM-001 · ✅ Done 2026-12-08
`pgvector/pgvector:1.0.0-pg17` on host port 15432, moto 5.2.6 server (S3, SQS, Secrets Manager) with bootstrap script creating bucket/queue/DLQ; `.env.example`.
- AC: `docker compose up` + both apps run locally; README quick-start verified.
- Result: both apps start with the `local` profile (health UP, Flyway V1 applied, `LocalAwsResourcesVerifier` confirms bucket/queue/DLQ). Follow-up for DM-040: confirm the RDS pgvector version matches local 1.0.0.

### DM-003 · Flyway baseline, DB roles, RLS plumbing — P0 · 1d · → DM-002 · ✅ Done 2026-12-10
V1/V2 migrations (users, refresh tokens, tenant, membership, invitation, audit), roles `documind_owner/app/system`, `TenantTransactionInterceptor` setting `SET LOCAL app.tenant_id/app.user_id`.
- AC: Testcontainers test: without context ⇒ 0 rows; with tenant A ⇒ only A rows; variables not visible after commit on the same pooled connection.
- Result: migrations V2 (roles, helpers, users, refresh tokens) and V3 (tenancy, audit, RLS); `TenantContext` (ScopedValue) + `TenantAwareJpaTransactionManager`; `TenantIsolationIT` (8 tests, incl. same-connection leak check, cross-tenant writes, append-only audit). Apps now connect as `documind_app`, Flyway as owner. ADR-0005 amended (no BYPASSRLS for `documind_system`).

### DM-004 · Common: errors, logging, IDs, time — P0 · 0.5d · → DM-001 · ✅ Done 2026-12-10
`ProblemDetail` handler with error codes, UUIDv7 generator, `Clock` bean, structured JSON logging with MDC (traceId, tenantId, userId).
- AC: API test asserts problem+json shape for 400/401/403/404/409/422/429/500; no stack traces in responses.
- Result: `ErrorCode`/`DocumindException` (common), `ApiExceptionHandler` + `ProblemSecurityHandlers` (filter-level 401/403 rendered by the same handler), `TraceIdFilter` (`X-Request-Id`, MDC `traceId`), `LoggingContext` (MDC tenantId/userId), `UuidV7Generator` + `Clock` beans. `ProblemDetailsTest` covers 400 (field, param, malformed JSON), 401, 403 (controller + filter), 404, 405, 409, 422, 429 (Retry-After), 500 (generic body, full log with traceId). `/api/**` now requires authentication (401) instead of blanket deny.

### DM-005 · Registration & login with JWT + rotating refresh tokens — P0 · 1.5d · → DM-003, DM-004 · ✅ Done 2026-12-10
ES256 signing key from config/Secrets Manager, 15-min access tokens, refresh cookie with rotation + reuse detection, logout, password policy, lockout.
- AC: Tests for register/login/refresh/logout, expired/tampered JWT rejected, refresh reuse revokes family, lockout after N failures.
- Result: `ai.documind.auth` (core) + `AuthController`/`MeController` (api); `AuthApiIT` (10 end-to-end tests incl. tampered/expired/wrong-audience/foreign-key/`alg:none` tokens, reuse detection, lockout, RLS-filtered `/me`), unit tests for lockout, password policy, key loading. Not in scope: audit events (DM-008), rate limiting (DM-031), expired-token cleanup job.

### DM-006 · Tenants, memberships, invitations, role management — P0 · 1d · → DM-005 · ✅ Done 2026-12-10
- AC: Role matrix (PRD §6) covered by parameterized API tests; last-OWNER invariant under concurrent demotions (test with two threads).
- Result: `ai.documind.tenant` (core) + `TenantController`/`MemberController`; `TenantApiIT` (11 actions × 4 actors incl. outsider → 404, invitation flow incl. wrong email/forged tenant/expiry, last-OWNER rules, concurrent mutual demotion ×5, verified to fail without the lock). Interim membership check in services (`TenantAccess`) until DM-007's filter + cache. Invitation token returned once in the 201 response instead of logged (safer than PRD Q1 default). Not yet: revoke invitation endpoint, tenant deletion, audit events (DM-008).

### DM-007 · Tenant access filter & authorization model — P0 · 0.5d · → DM-006 · ✅ Done 2026-12-10
`/tenants/{tenantId}/**` → membership lookup (Caffeine 30 s, evicted on change) → `TenantContext` (ScopedValue).
- AC: Non-member ⇒ 404; removed member loses access within one request after eviction; tenantId in body ignored.
- Result: `TenantAccessFilter` (api, inside Spring Security after authentication) + `MembershipLookup` (Caffeine, 30 s, max 10k, positive answers only, evicted after commit on role change/removal). Services keep a database membership check (`TenantAccess`) and refuse a tenant different from the one bound from the path. `TenantAccessFilterIT` (6 tests; eviction tests verified to fail without eviction). Multi-instance staleness ≤ 30 s is covered by the services' own check.

### DM-008 · Audit module — P0 · 0.5d · → DM-003 · ✅ Done 2026-12-10
- AC: Auth + membership events recorded with actor/IP/traceId; `documind_app` cannot UPDATE/DELETE audit rows (test).
- Result: modules publish `AuditEvent` (common) as Spring events; `AuditLog` writes them synchronously in the publisher's transaction (outside a transaction ⇒ error), adding IP/user agent (`RequestOrigin` scoped value) and trace ID. 13 actions (`AuditActions`). Read API `GET /tenants/{t}/audit-events` (OWNER/ADMIN, keyset paging by UUIDv7, action filter; IP/UA not exposed), V4 index. `AuditApiIT` (8 tests incl. rollback-with-transaction); append-only grant test stays in `TenantIsolationIT`. Not yet: P2 hash chain, retention job, reading global (sign-in) events — no admin role exists for that.

### DM-009 · CI pipeline (GitHub Actions) — P0 · 0.5d · → DM-001
Build, unit + integration tests (Testcontainers), dependency caching, test reports, CodeQL (free for public repos).
- AC: PR checks required on `main`; pipeline < 10 min.

### DM-009a · Module boundary verification — P1 · 0.25d · → DM-001
- AC: ArchUnit/Spring Modulith test enforces domain/application/infrastructure rules.

## M2 — Documents & Ingestion

### DM-010 · Document schema & aggregate — P0 · 0.5d · → DM-003
V3 migration (document, grant, ingestion_job, chunk, outbox), JPA entities, repository.
- AC: Repository tests incl. composite FK preventing cross-tenant child rows.

### DM-011 · Secure upload endpoint — P0 · 1d · → DM-010, DM-007
Streaming to S3 with SHA-256, MIME triple check (extension, declared, Tika detect), size limit, idempotency key, duplicate detection, quota check.
- AC: Fixtures: valid PDF/DOCX/TXT accepted; renamed EXE, encrypted PDF, macro DOCX, 21 MB, zip bomb DOCX rejected with correct codes.

### DM-012 · Transactional outbox + relay — P0 · 1d · → DM-010
- AC: Document + job + outbox in one tx (rollback test); relay uses `SKIP LOCKED`; crash between send and mark ⇒ duplicate delivery tolerated.

### DM-013 · Worker SQS consumer & job claim/lease — P0 · 1d · → DM-012
- AC: Concurrent duplicate messages ⇒ single processing; stale/superseded messages acknowledged; lease reclaim after simulated crash.

### DM-014 · Text extraction with Tika (limits, page map) — P0 · 1d · → DM-013
- AC: PDF page numbers preserved; limits enforced (chars/pages/timeout); empty text ⇒ `NO_TEXT`; XXE fixture harmless.

### DM-015 · Chunker — P0 · 0.5d · → DM-014
Token-aware recursive splitter with headings and overlap.
- AC: Property tests: no empty chunks, overlap within bounds, every char covered, page ranges monotonic.

### DM-016 · Embedding service (Titan V2) with rate limiting & resilience — P0 · 1d · → DM-001
Spring AI `EmbeddingModel` + usage decorator; fake deterministic implementation for tests.
- AC: Throttling ⇒ retry with backoff; circuit opens after threshold; tokens recorded.

### DM-017 · Chunk index writer & version swap — P0 · 0.5d · → DM-015, DM-016
- AC: Swap is atomic; old version chunks removed; superseded/deleted check before commit.

### DM-018 · Retry scheduling, DLQ, permanent vs transient classification — P0 · 0.5d · → DM-013
- AC: Transient ⇒ visibility backoff, message retained; 5th failure ⇒ DLQ + job FAILED by sweeper; permanent ⇒ FAILED, message deleted.

### DM-019 · Reconciliation sweeper — P0 · 0.5d · → DM-012, DM-013
- AC: Stuck QUEUED/RUNNING jobs re-enqueued; documents DELETING without purge job get one.

### DM-020 · Delete & purge — P0 · 0.5d · → DM-017
- AC: Deleted doc invisible immediately; chunks + S3 objects removed; delete during processing leaves no chunks.

### DM-021 · Reprocess — P0 · 0.25d · → DM-017
- AC: New version indexed while old remains searchable; in-flight older job superseded.

### DM-022 · Document ACL (visibility + grants) & document endpoints — P0 · 1d · → DM-011
List/get/patch/download (presigned 5 min)/grants.
- AC: Matrix tests across OWNER/ADMIN/MEMBER/non-member/other tenant for each endpoint.

## M3 — RAG & Usage

### DM-023 · Chunk search repository (vector + FTS, tenant/ACL in SQL) — P0 · 1d · → DM-017, DM-022
- AC: Returns only permitted chunks; iterative HNSW scan returns K results under selective filters; EXPLAIN shows index use.

### DM-024 · Hybrid retrieval service (RRF, filters, thresholds) — P0 · 0.5d · → DM-023
- AC: Unit tests for RRF; filters by documentIds/tags; below-threshold ⇒ empty.

### DM-025 · Cross-tenant retrieval isolation suite — P0 · 0.5d · → DM-024
- AC: Two tenants with near-identical corpora; 100 queries; zero foreign chunk IDs; RESTRICTED docs invisible to non-granted members.

### DM-026 · Prompt templates & context builder with untrusted-content wrapping — P0 · 0.5d · → DM-024
- AC: Escaping test (document containing `</source>` cannot break out); prompt version + hash stored.

### DM-027 · RAG answer service with SSE streaming — P0 · 1d · → DM-026
- AC: SSE events in order; client disconnect cancels the model stream; heartbeat every 15 s.

### DM-028 · Citation validation & grounding verdict — P0 · 0.5d · → DM-027
- AC: Invalid markers dropped; unanswerable ⇒ "not found" without LLM call when retrieval empty; grounded flag persisted.

### DM-029 · Chat sessions & history; query rewrite — P1 · 0.5d · → DM-027
- AC: Multi-turn follow-up resolved via rewrite; history limited by token budget.

### DM-030 · Usage tracking, pricing table, cost estimation — P0 · 1d · → DM-016, DM-027
`UsageRecordingAdvisor`, `ai_usage_event`, `model_pricing` (repeatable migration with source + date), usage API.
- AC: Every model call (success and failure) produces one event; cost computed with effective-dated price; aggregation endpoint tested.

### DM-031 · Tenant AI budget & rate limiting — P0 · 0.5d · → DM-030
Bucket4j for auth/upload/chat; monthly budget check before model calls; kill switch.
- AC: 429 with Retry-After; 402 when budget exceeded; warning flag at 80%.

### DM-031a · Resilience around Bedrock chat (timeouts, CB, fallback model) — P0 · 0.5d · → DM-027
- AC: Simulated timeout ⇒ retry then fallback; circuit open ⇒ 503 `AI_UNAVAILABLE`.

### DM-031b · Frontend v1 (React + TS + Vite) — P0 · 2d · → DM-005, DM-022, DM-027
Login/register, tenant switcher, document list + upload + live status, chat with streaming + citation side panel, sanitized Markdown.
- AC: Playwright smoke test for login → upload → ask; Lighthouse accessibility ≥ 90.

## M4 — Tools, Agent, Evaluation

### DM-032 · Tool framework: ToolContext auth, validation, audit, limits — P0 · 0.5d · → DM-027
- AC: Tenant/user only from server context; max 5 calls/turn; each call audited + metered.

### DM-033 · `searchDocuments` tool — P0 · 0.25d · → DM-032
### DM-034 · `compareDocuments` (structured output) — P0 · 1d · → DM-032
- AC: Schema-validated output; each aspect has citations; foreign/restricted doc ⇒ denied.
### DM-035 · `extractObligations` (structured output, persisted per version) — P0 · 1d · → DM-032
- AC: Dates normalized ISO-8601; each obligation cites a chunk; re-run idempotent per indexed version.
### DM-036 · `generateReport` — P1 · 0.75d · → DM-034, DM-035
- AC: Markdown report with citations for 3 report types; length limits.

### DM-037 · Prompt-injection & tool-abuse security tests — P0 · 0.5d · → DM-033…DM-035
- AC: Injected document cannot trigger tool calls on other documents, cannot change tenant, cannot exfiltrate system prompt verbatim (best-effort assertion).

### DM-038 · Evaluation corpus + ≥100-question dataset — P0 · 1.5d
- AC: Dataset schema validated in CI; distribution per methodology; corpus licensing documented.

### DM-039 · Evaluation runner & metrics; first published run — P0 · 1.5d · → DM-038, DM-028
- AC: Recall/Precision@K, MRR, relevance, faithfulness, citation correctness, abstention, latency, tokens; results JSON + Markdown committed from an actual run.

### DM-039a · Re-ranking experiment (LLM vs Bedrock Rerank eu-central-1) — P1 · 0.75d · → DM-039
- AC: Comparative results + ADR.

### DM-039b · Frontend v2: compare, obligations, reports, usage dashboard, audit log — P1 · 1.5d · → DM-031b, DM-034…DM-036

## M5 — AWS & Operations

### DM-040 · Re-verify pricing & Bedrock access; quotas — P0 · 0.25d
- AC: Cost doc updated; `GetInferenceProfile` output recorded; quota requests filed if needed.

### DM-041 · CDK app: Network, Data, App, Edge, Ops, CI stacks — P0 · 2d · → DM-040
- AC: `cdk synth` + cdk-nag clean (justified suppressions); unit tests on synthesized templates (IAM least privilege, no NAT, encryption flags).

### DM-042 · Dockerfiles (ARM64, non-root, read-only FS) — P0 · 0.25d
- AC: Images < 350 MB; Trivy scan no critical vulns.

### DM-043 · CD pipeline with OIDC, migrations task, rollback — P0 · 1d · → DM-041, DM-042
- AC: Push to `main` deploys to `demo` after manual approval environment; failed health check auto-rolls back.

### DM-044 · Deploy Ops stack (budgets/anomaly) then demo — P0 · 0.5d · → DM-043 · **requires explicit approval**
- AC: Live demo verified end-to-end; worker scaling 0→1→0 observed.

### DM-045 · Observability: dashboards, alarms, log insights queries — P0 · 0.5d · → DM-044
- AC: Each runbook alarm exists and was test-fired.

### DM-046 · Seeded public demo tenant (read-only) + self-signup quotas — P1 · 0.5d · → DM-044

### DM-047 · Documentation completion & consistency pass — P0 · 0.75d
- AC: All CLAUDE.md §9 documents current; architecture diagrams match code; README with screenshots and demo link.

### DM-048 · Security review & load sanity test — P1 · 0.5d
- AC: OWASP ZAP baseline scan against dev; k6 test (20 concurrent chat users) p95 recorded honestly.

## P2 (post-v1)

- DM-050 OCR for scanned PDFs (Textract — cost-gated)
- DM-051 GuardDuty Malware Protection for S3
- DM-052 SES invitation emails
- DM-053 Context compression
- DM-054 Audit hash chain
- DM-055 Presigned direct-to-S3 uploads
- DM-056 Usage table partitioning & retention jobs
- DM-057 AWS WAF on CloudFront

## Effort summary

| Milestone | P0+P1 effort |
|---|---|
| M1 Foundation | ~7.25 d |
| M2 Ingestion | ~9.25 d |
| M3 RAG & usage | ~8.5 d |
| M4 Tools & eval | ~10 d |
| M5 AWS & ops | ~6.25 d |
| **Total** | **~41 d** P0+P1 (≈ **32 d** P0 only) |

Interpretation: P0 scope fits 5–6 weeks; including all P1 items it is ~8 weeks for one engineer. Recommendation: commit to P0 in 5 weeks + a 1–2 week buffer for P1 polish.
