# Implementation Roadmap (5 weeks) and Milestone Definitions of Done

Status: **Proposed** · Backlog details: [backlog.md](backlog.md) · Risks: §4

Assumes one engineer working full-time with AI assistance. Estimated effort (see backlog): **~32 days
for P0 scope, ~41 days including P1**. A strict 5-week (25-day) schedule holds only for a trimmed P0
core; plan 5 weeks + 1–2 weeks buffer, with P1 items moving to week 6+.

```mermaid
gantt
    title DocuMind AI — 5-week plan
    dateFormat  YYYY-MM-DD
    axisFormat  W%W
    section M1 Foundation
    Skeleton, CI, compose, Flyway         :m1a, 2026-12-14, 2d
    Auth, tenants, RLS, audit             :m1b, after m1a, 3d
    section M2 Ingestion
    Upload, S3, outbox, SQS               :m2a, after m1b, 3d
    Worker, Tika, chunking, embeddings    :m2b, after m2a, 3d
    section M3 RAG
    Retrieval, hybrid, citations          :m3a, after m2b, 3d
    Chat SSE, usage & quotas, frontend v1 :m3b, after m3a, 3d
    section M4 Tools + Eval
    Tools/agent                           :m4a, after m3b, 3d
    Eval harness + dataset, frontend v2   :m4b, after m4a, 4d
    section M5 AWS
    CDK, deploy (approval), ops, docs     :m5, after m4b, 5d
```

## M1 — Foundation (Week 1, ~5 days)

**Objective:** a running, tested, secure multi-tenant skeleton.

Scope: DM-001…DM-009 (multi-module Maven build, Docker Compose, Flyway V1–V2, error handling, logging,
registration/login/JWT/refresh, tenants/memberships/invitations, RLS plumbing, audit, CI).

**Definition of Done**
- `./mvnw verify` green locally and in GitHub Actions (unit + Testcontainers integration tests).
- Java 25 + Boot 4.1.x + Spring AI 2.0.x dependency tree resolves; startup smoke test passes; versions pinned.
- User can register, log in, refresh, log out, create a tenant, invite and accept, change roles (API tests).
- RLS active: integration test proves a query without `app.tenant_id` returns zero rows and a foreign tenant ID returns 404.
- Module boundary test passes.
- Audit events written for auth and membership actions.
- ADRs 0001–0006 accepted; README quick-start works on a clean machine.

## M2 — Documents & Reliable Ingestion (Week 2, ~6 days)

**Objective:** upload a document and see it indexed reliably.

Scope: DM-010…DM-022.

**Definition of Done**
- Upload PDF/DOCX/TXT ≤ 20 MB with validation; invalid/malicious fixtures rejected with correct codes.
- End-to-end test (Testcontainers Postgres + moto S3/SQS + fake embeddings): upload → INDEXED with chunks, page numbers.
- Failure tests pass: duplicate messages, worker crash mid-job (lease reclaim), Bedrock throttling/timeouts, permanent failures, reprocess supersession, delete during processing, outbox relay duplicate.
- DLQ configured locally; sweeper recovers stuck jobs.
- Document ACL (TENANT/RESTRICTED + grants) enforced on all document endpoints with cross-tenant tests.
- Real Bedrock smoke test (manual, tagged) indexes a sample PDF with Titan V2 in eu-north-1.
- `ingestion-pipeline.md` updated with actual behaviour; runbook DLQ procedure written.

## M3 — RAG Engine & Usage Tracking (Week 3, ~6 days)

**Objective:** ask questions and get streamed, cited, validated answers; every model call is metered.

Scope: DM-023…DM-031.

**Definition of Done**
- Hybrid retrieval with tenant + ACL filters in SQL; isolation test with 2 tenants × similar docs shows 0 leaks.
- SSE chat streaming with `meta/delta/citations/done/error` events; history persisted.
- Citation validator + "not found" path implemented and tested (including unanswerable questions).
- Usage events recorded for chat, rewrite, embeddings with token counts, latency, status, cost from `model_pricing`.
- Tenant budget enforcement (80% warning, 100% block) tested.
- Resilience: Bedrock timeout → retry → fallback/503 tested with WireMock or stubbed client.
- Minimal React UI: login, tenant switcher, upload list with statuses, chat with citations.

## M4 — AI Tools, Agent & Evaluation (Week 4, ~7 days)

**Objective:** tools work with backend authorization; quality is measured reproducibly.

Scope: DM-032…DM-039.

**Definition of Done**
- `searchDocuments`, `compareDocuments`, `extractObligations`, `generateReport` implemented with structured output, validation, authorization, audit, usage.
- Security tests: tool called with a foreign/restricted document ID → denied; tool loop capped.
- Prompt-injection fixture does not change tool behaviour or leak data (tested).
- ≥ 100-question dataset + corpus committed; eval CLI produces JSON + Markdown results; one full run executed and published with real numbers.
- Re-ranking option evaluated against baseline; decision recorded in an ADR.
- Frontend: compare view, obligations table, report view, usage dashboard.

## M5 — AWS Deployment, Operations & Polish (Week 5, ~5 days)

**Objective:** reproducible, observable, cost-guarded public demo.

Scope: DM-040…DM-048.

**Definition of Done**
- CDK synth passes with cdk-nag; `cdk diff` reviewed; **user approval obtained before first deploy**.
- Budgets + anomaly detection deployed before any other stack.
- GitHub Actions: build/test on PR; on `main`: images to ECR (OIDC), migration task, ECS deploy with rollback; frontend to S3 + CloudFront invalidation.
- Deployed demo verified end-to-end (register → upload → indexed → cited answer) and recorded; worker scales 0→1→0.
- Alarms fire in a controlled test (DLQ message injected).
- All docs in CLAUDE.md §9 complete and consistent with the implementation; cost estimate updated with first-week actuals from Cost Explorer.

## 4. Main technical risks

| # | Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|---|
| R1 | Library incompatibility with Boot 4 / Jackson 3 / Java 25 (Resilience4j starter, Bucket4j, Tika deps) | ~~Medium~~ Low | Medium | **Resolved by DM-001 (2026-12-08):** full set works on Boot 4.1.3 / Java 25; only residual is Jackson 2 via springdoc's swagger-core, contained by ADR-0013 guardrails |
| R2 | Claude Haiku/Sonnet 5.5 only via EU geo profiles; IDs/pricing not yet confirmed; quotas in eu-north-1 may be low | Medium | High | Model IDs in config; verify via `GetInferenceProfile`; Nova Lite in-region fallback; request quota increases early |
| R3 | No reranker in eu-north-1 | High (certain) | Low | LLM rerank or EU cross-region Rerank; measured in eval |
| R4 | HNSW + RLS/ACL filtering degrading recall or latency | Medium | Medium | pgvector 0.8 iterative scans; filter tests; fallback to exact search for small tenants |
| R5 | Titan V2 one-text-per-call throughput limits ingestion speed | Medium | Medium | Client-side rate limiting + concurrency; batch inference not needed at demo scale |
| R6 | SSE through CloudFront + ALB buffering/timeouts | Medium | Medium | Disable caching/compression on `/api/*` SSE, ALB idle timeout 300 s, heartbeat comments every 15 s; test early in M3 against a deployed dev stack |
| R7 | RLS + connection pooling misconfiguration leaking context | Low | Critical | `SET LOCAL` only inside transactions; test asserting variable is empty after commit; no RLS context outside TX |
| R8 | Scope creep vs. 5 weeks (frontend, eval dataset authoring) | High | Medium | Strict P0/P1/P2; frontend kept minimal; dataset generation scripted |
| R9 | Fargate cold start of worker (JVM + Tika) slows first ingestion | Medium | Low | Accept 1–2 min; Java 25 AOT cache/CDS; optional min 1 during demos |
| R10 | LocalStack licensing change | Certain | Low | moto server (ADR-0009) |
| R11 | Demo abuse → Bedrock costs | Medium | High | Budgets, per-tenant caps, rate limits, kill switch |
