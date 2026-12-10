# DocuMind AI — Product Requirements Document

Status: **Draft for review** · Version 0.1 · 2026-12-08

## 1. Summary

DocuMind AI is a multi-tenant SaaS platform where organizations upload internal documents
(PDF, DOCX, TXT), have them processed and indexed automatically, and query them through an AI
assistant that answers with **verifiable citations**. It also offers document comparison,
obligation/date extraction and AI-generated reports, with per-tenant usage and cost tracking.

Primary goal: a production-grade portfolio project that demonstrates senior Java backend,
AI engineering and AWS cloud engineering. Secondary goal: keep the always-on demo at
~$60–100/month.

## 2. Personas

| Persona | Description | Key needs |
|---|---|---|
| **Tenant Owner** | Creates the workspace (company). | Invite members, manage roles, see usage & cost. |
| **Tenant Admin** | Manages documents & members. | Upload, permission, reprocess, delete, audit. |
| **Member** | Knowledge worker. | Ask questions, get cited answers, compare contracts, extract obligations. |
| **Portfolio reviewer** | Recruiter / hiring engineer. | Live demo, readable architecture docs, evaluation results, tests. |

## 3. Goals and non-goals

### Goals (v1)
- G1. Self-service registration, tenant creation, invitations, roles OWNER/ADMIN/MEMBER.
- G2. Secure upload of PDF/DOCX/TXT ≤ 20 MB with validation and S3 storage.
- G3. Reliable asynchronous ingestion with status tracking, retries, DLQ, reprocessing, deletion.
- G4. RAG chat with streaming, citations that resolve to document/page/excerpt, and explicit
  "insufficient evidence" when retrieval does not support an answer.
- G5. Agent tools: `searchDocuments`, `compareDocuments`, `extractObligations`, `generateReport`.
- G6. Reproducible evaluation (≥100 questions) with retrieval & answer metrics.
- G7. AI usage and estimated cost per tenant, with configurable pricing.
- G8. Strict tenant isolation verified by automated tests.
- G9. AWS deployment reproducible with CDK; CI/CD with GitHub Actions.

### Non-goals (v1)
- SSO/SAML, SCIM, billing/payments (cost tracking only, no invoicing).
- OCR of scanned PDFs (detected and reported as `UNSUPPORTED_CONTENT`; backlog P2).
- Real-time collaborative editing, document versioning UI beyond reprocess.
- Multi-region, Multi-AZ, horizontal autoscaling of the API.
- Languages other than English for evaluation (the system works with others, but is not evaluated).

## 4. Functional requirements

### 4.1 Identity & tenancy
- FR-1 Register with email + password; email uniqueness; password policy (≥12 chars, breached-list check P2).
- FR-2 Login returns short-lived access token (15 min) + rotating refresh token (7 days).
- FR-3 A user can create tenants (becomes OWNER) and belong to many tenants.
- FR-4 OWNER/ADMIN invite users by email (invitation token, 7-day expiry; email delivery stubbed/logged in v1).
- FR-5 Role matrix (see §6). Exactly ≥1 OWNER per tenant at all times.
- FR-6 All tenant-scoped endpoints are under `/api/v1/tenants/{tenantId}/…`; membership is validated server-side on every request.

### 4.2 Documents
- FR-7 Upload PDF/DOCX/TXT; validate extension, declared MIME **and** detected magic bytes; max 20 MB; reject encrypted/macro-enabled files.
- FR-8 Store original in S3 under `tenants/{tenantId}/documents/{documentId}/v{version}`; SSE-KMS (AWS-managed key) or SSE-S3.
- FR-9 Metadata: title, original filename, size, SHA-256, MIME, page count, language, tags, uploader, visibility.
- FR-10 Status lifecycle: `UPLOADED → QUEUED → PROCESSING → INDEXED | FAILED`, plus `DELETING → DELETED`.
- FR-11 Visibility: `TENANT` (all members) or `RESTRICTED` (uploader + explicit grants). ADMIN/OWNER can see all.
- FR-12 Reprocess (new ingestion version; old index stays live until the new one succeeds).
- FR-13 Delete: immediately invisible to search/chat; asynchronous purge of chunks, embeddings and S3 object.
- FR-14 Duplicate detection by SHA-256 within a tenant (warn, allow override).

### 4.3 Ingestion
- FR-15 Pipeline: S3 → SQS → Worker → Tika extraction → chunking → embeddings → pgvector.
- FR-16 Idempotent processing; duplicate messages produce no duplicate chunks.
- FR-17 Transient failures retried with exponential backoff; poison messages go to the DLQ after 5 receives.
- FR-18 Permanent failures (corrupt, encrypted, empty, unsupported) end in `FAILED` with a user-readable reason.
- FR-19 Progress: chunk count, pages, tokens embedded, duration.

### 4.4 RAG chat
- FR-20 Chat sessions per user per tenant; history persisted.
- FR-21 Answers streamed via Server-Sent Events.
- FR-22 Each claim cites `[n]` markers that map to (document, page range, excerpt, chunk id).
- FR-23 Retrieval honors tenant + document permissions + optional filters (document IDs, tags, date range).
- FR-24 If no retrieved chunk supports the answer, respond with an explicit "not found in your documents" result (`grounded=false`).
- FR-25 Citations are validated server-side (cited chunk must have been in the context).

### 4.5 AI tools / agent
- FR-26 `searchDocuments(query, filters)` — semantic + keyword search, returns snippets.
- FR-27 `compareDocuments(docA, docB, aspects?)` — structured diff of clauses (structured output).
- FR-28 `extractObligations(documentId)` — obligations, parties, dates, conditions, with citations (structured output, persisted).
- FR-29 `generateReport(type, documentIds)` — Markdown report (e.g., contract summary, obligation calendar).
- FR-30 Tools execute with the caller's identity; arguments validated; no SQL or code execution.

### 4.6 Usage & cost
- FR-31 Record for every model call: tenant, user, feature, model ID, input/output tokens, latency, status, estimated cost.
- FR-32 Pricing table is configurable with effective dates and a documented source.
- FR-33 Usage dashboard: per day/model/feature; tenant monthly soft quota (configurable) with 80% warning and 100% block.

### 4.7 Audit
- FR-34 Append-only audit log for: auth events, membership changes, document upload/delete/reprocess/permission changes, tool invocations, quota blocks.
- FR-35 OWNER/ADMIN can read their tenant's audit log.

### 4.8 Evaluation
- FR-36 Versioned dataset of ≥100 questions over a public/synthetic corpus with gold chunks and reference answers.
- FR-37 CLI/profile run producing Recall@K, Precision@K, MRR, answer relevance, faithfulness, citation correctness, latency, tokens; results committed as JSON + Markdown.

## 5. Non-functional requirements

| ID | Category | Requirement (v1 target) |
|---|---|---|
| NFR-1 | Security | OWASP ASVS L2-inspired; tenant isolation enforced in app **and** DB (RLS). |
| NFR-2 | Privacy | Data and model inference remain in EU regions. |
| NFR-3 | Latency | Chat time-to-first-token p95 < 4 s; search API p95 < 800 ms (excluding cold start). |
| NFR-4 | Ingestion | 20-page PDF indexed < 2 min p95 when worker is warm; < 5 min including scale-from-zero. |
| NFR-5 | Reliability | No lost documents: every upload ends in a terminal state or is visible in DLQ/alarms. |
| NFR-6 | Cost | Always-on demo ≤ $100/month at demo traffic; AWS Budget alerts at 50/80/100%. |
| NFR-7 | Observability | Structured JSON logs with `traceId`, `tenantId`, `userId`; key metrics & alarms in CloudWatch. |
| NFR-8 | Maintainability | Module boundaries verified by tests; ≥80% line coverage on domain/application services. |
| NFR-9 | Portability | Full local stack via `docker compose up` (no AWS needed except Bedrock, which can be stubbed). |

## 6. Role & permission matrix

| Action | OWNER | ADMIN | MEMBER |
|---|---|---|---|
| Manage tenant settings, delete tenant | ✅ | ❌ | ❌ |
| Invite / remove members, change roles | ✅ (all) | ✅ (MEMBER only) | ❌ |
| Upload document | ✅ | ✅ | ✅ |
| View TENANT-visible documents | ✅ | ✅ | ✅ |
| View RESTRICTED document | ✅ | ✅ | uploader or granted |
| Delete / reprocess any document | ✅ | ✅ | own only |
| Change document permissions | ✅ | ✅ | own only |
| Chat / tools | ✅ | ✅ | ✅ (over visible docs) |
| View usage & cost | ✅ | ✅ | own usage |
| View audit log | ✅ | ✅ | ❌ |

Interpretation (DM-006): "ADMIN — MEMBER only" means an ADMIN may invite people as MEMBER, remove MEMBERs, and
cannot grant ADMIN/OWNER or act on ADMINs/OWNERs; those need an OWNER (no privilege escalation). Ownership is granted
only by an OWNER's role change, never by invitation. Anyone may leave a tenant. A tenant always keeps ≥ 1 OWNER.
Non-members get 404 for every tenant URL, so tenant IDs cannot be probed.

## 7. Success metrics (portfolio)

- Evaluation: Recall@8 ≥ 0.85, citation correctness ≥ 0.90, faithfulness ≥ 0.85 on the published dataset (targets, not claims — actual numbers reported only after runs).
- Zero cross-tenant leaks in the automated isolation suite.
- Demo cost within budget for 30 consecutive days.

## 8. Open questions (with recommended defaults)

| # | Question | Recommended default |
|---|---|---|
| Q1 | Email delivery for invitations? | Log invitation link in v1; Amazon SES in P2 (sandbox is free-ish, needs domain verification). |
| Q2 | Public demo sign-up open to anyone? | Yes, but with tight per-tenant quota (e.g., 20 docs, $1/month AI budget) + CAPTCHA-less rate limits; seeded read-only demo tenant. |
| Q3 | Evaluation corpus? | Public-domain/synthetic contracts and policies generated once and committed (no copyrighted material). |
| Q4 | Custom domain? | Optional; CloudFront default domain works. Route 53 adds $0.50/month. |
