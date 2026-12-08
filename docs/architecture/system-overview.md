# System Architecture Overview

Status: **Proposed** · 2026-12-08

## 1. Architectural style

A **modular monolith** in one Maven multi-module repository, producing **two deployable
application roles** from shared domain modules:

| Role | Artifact | Responsibilities | Scaling |
|---|---|---|---|
| **API** | `documind-api` (Spring Boot, Spring MVC + SSE) | REST API, auth, tenancy, uploads, RAG chat, tools, usage, audit, outbox relay, reconciliation sweeper | 1 Fargate task (0.5 vCPU / 1 GB) |
| **Worker** | `documind-worker` (Spring Boot, no web server except actuator) | SQS consumer: extraction (Tika), chunking, embeddings, indexing, purge jobs | 0–1 Fargate tasks, scaled on SQS depth |

Why two roles: Tika/PDFBox parsing is memory- and CPU-spiky and must not degrade chat latency;
the worker can scale to zero when idle. Why not microservices: one team, one database, shared
domain model, and transactional consistency matter more than independent deployability. See ADR-0001.

Spring MVC (servlet) is chosen over WebFlux. Virtual threads (`spring.threads.virtual.enabled=true`)
give cheap blocking I/O for Bedrock and JDBC calls; SSE streaming works with `SseEmitter` /
`Flux` return types from Spring AI's `ChatClient.stream()`. WebFlux would add complexity without
benefit at this scale.

## 2. High-level diagram

```mermaid
flowchart LR
    U[User browser<br/>React SPA] -->|HTTPS| CF[CloudFront]
    CF -->|static| S3W[(S3 web bucket)]
    CF -->|/api/*| ALB[Application Load Balancer]
    ALB --> API[API task<br/>Spring Boot]
    API -->|JDBC + RLS| PG[(RDS PostgreSQL 17<br/>+ pgvector)]
    API -->|PutObject/GetObject| S3D[(S3 documents bucket)]
    API -->|SendMessage via outbox| Q[[SQS ingestion queue]]
    Q -->|5 failed receives| DLQ[[SQS DLQ]]
    Q --> W[Worker task<br/>Spring Boot]
    W --> S3D
    W --> PG
    W -->|InvokeModel Titan V2| BR[Amazon Bedrock<br/>eu-north-1 + EU geo profiles]
    API -->|Converse / ConverseStream| BR
    API & W --> CW[CloudWatch Logs & Metrics]
    API & W --> SM[Secrets Manager]
```

## 3. Module structure (code)

```
documind-ai/
├── pom.xml                          # parent: Java 25, Boot 4.1.x BOM, Spring AI 2.0.x BOM, Spring Cloud AWS 4.x BOM
├── documind-common/                 # shared kernel: ids, errors, tenant context, time, JSON, logging
├── documind-core/                   # domain + application modules (no web layer)
│   └── src/main/java/ai/documind/
│       ├── auth/        (domain, application, infrastructure)
│       ├── tenant/
│       ├── user/
│       ├── document/
│       ├── ingestion/
│       ├── rag/
│       ├── agent/
│       ├── evaluation/   # dataset model + metric calculators (runner lives in documind-eval)
│       ├── billing/      # usage events, pricing, quotas
│       └── audit/
├── documind-api/                    # Spring Boot app: controllers, security config, SSE, outbox relay
├── documind-worker/                 # Spring Boot app: SQS listeners, Tika, chunker, embedding pipeline
├── documind-eval/                   # CLI runner for offline evaluation (independent of chat flow)
├── frontend/                        # React + TypeScript + Vite
├── infra/                           # AWS CDK (Java), separate Maven build
├── docker/                          # compose files, init SQL, moto bootstrap
├── docs/
└── .github/workflows/
```

Package convention inside each domain module:

```
ai.documind.document
├── domain/          # entities, value objects, domain services, repository ports (interfaces only when ≥2 impls or for testing seams)
├── application/     # use-case services (transaction boundaries live here), commands, DTOs
├── infrastructure/  # JPA repositories, S3 adapters, SQS adapters, Bedrock adapters
└── api/             # (in documind-api module) REST controllers + request/response DTOs
```

Rules (verified by an ArchUnit/Spring Modulith test):
- `domain` depends on nothing but `common`.
- Cross-module calls go through the other module's `application` services or published events —
  never into another module's `infrastructure`.
- Controllers contain no business logic; they map DTOs and call one application service.
- JPA entities never leave the `application` layer; responses are immutable `record` DTOs.

## 4. Key runtime flows

### 4.1 Upload → index
1. `POST /tenants/{t}/documents` (multipart). API validates membership, size, type (Tika `detect` on the first bytes), computes SHA-256 while streaming to S3.
2. In **one transaction**: insert `document` (status `QUEUED`), `ingestion_job` (version 1), `outbox_message`, `audit_event`.
3. Outbox relay (`SELECT … FOR UPDATE SKIP LOCKED`) publishes `{jobId, documentId, tenantId, version}` to SQS; marks message sent.
4. Worker receives → claims the job with a conditional `UPDATE` (lease). Duplicate/stale messages are acknowledged without work.
5. Download from S3 → Tika extract (with limits) → chunk → embed (rate-limited, Resilience4j retry) → insert chunks for that version → in a final transaction flip `document.indexed_version` and delete older-version chunks.
6. Status `INDEXED`; usage event recorded for embedding tokens.

Details and failure semantics: [ingestion-pipeline.md](ingestion-pipeline.md).

### 4.2 Ask a question
1. `POST /tenants/{t}/chat/sessions/{s}/messages` with `Accept: text/event-stream`.
2. Membership + quota check → (optional) query rewrite → embed query → hybrid retrieval with tenant + ACL filter → rerank → build context with delimited untrusted excerpts.
3. `ChatClient.stream()` on Claude Haiku 5.5 (EU profile). Tokens streamed as SSE `delta` events.
4. On completion: parse citation markers, validate against context, compute `grounded`, persist message + citations + usage event; emit SSE `citations` and `done` events.

Details: [rag-pipeline.md](rag-pipeline.md).

## 5. Cross-cutting concerns

| Concern | Approach |
|---|---|
| Tenant isolation | Path-scoped tenant → `TenantAccessFilter` validates membership → `TenantContext` (ScopedValue) → `SET LOCAL app.tenant_id` per transaction → PostgreSQL RLS. See ADR-0005 and threat model. |
| Transactions | `@Transactional` only on application services; no transactions spanning Bedrock calls; outbox for DB+queue consistency. |
| Errors | `@RestControllerAdvice` → RFC 9457 `ProblemDetail` with stable `type` URIs and `errorCode`; no stack traces/ids from other tenants in responses. |
| Logging | Logback JSON (Boot 4 structured logging `logging.structured.format.console=ecs`), MDC: `traceId`, `tenantId`, `userId`, `documentId`, `jobId`. No document text or prompts at INFO. |
| Tracing/metrics | Micrometer + OTLP-compatible tracing (optional), CloudWatch metrics via Micrometer CloudWatch registry (low-cardinality tags only). |
| Configuration | Environment variables / `application.yml` placeholders; secrets from Secrets Manager injected as ECS secrets. |
| Resilience | Resilience4j (or Spring 7 core resilience) retry + circuit breaker + bulkhead around Bedrock; timeouts on every external call. |
| Rate limiting | Bucket4j per user + per tenant for auth, upload, chat endpoints. |
| Idempotency | `Idempotency-Key` header on upload; job ledger in worker; outbox message IDs as SQS deduplication attribute (logged). |

## 6. Related documents

- [C4 Context](c4-context.md) · [C4 Container/Component](c4-container.md)
- [Domain model](domain-model.md) · [Database schema](database-schema.md)
- [Ingestion pipeline](ingestion-pipeline.md) · [RAG pipeline](rag-pipeline.md)
- [AWS infrastructure](aws-infrastructure.md) · [Cost estimate](../cost/aws-cost-estimation.md)
- [Threat model](../security/threat-model.md) · [ADRs](../adr/)
- [Compatibility assessment](tech-stack-compatibility.md)
