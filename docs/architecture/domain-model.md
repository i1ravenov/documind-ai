# Domain Model

Status: **Proposed**

## 1. Bounded contexts → modules

| Module | Aggregates / key types | Owns tables |
|---|---|---|
| `user` | **User** (email, passwordHash, status) | `app_user` |
| `auth` | RefreshToken, LoginAttempt, SigningKey (config) | `refresh_token` |
| `tenant` | **Tenant**, **Membership** (role), Invitation | `tenant`, `tenant_membership`, `tenant_invitation` |
| `document` | **Document** (metadata, status, versions, visibility), DocumentGrant | `document`, `document_grant` |
| `ingestion` | **IngestionJob**, Chunk (write side), OutboxMessage | `ingestion_job`, `document_chunk`, `outbox_message` |
| `rag` | ChatSession, ChatMessage, Citation, RetrievedChunk (read model) | `chat_session`, `chat_message` |
| `agent` | ToolInvocation, ObligationExtraction, Report | `tool_invocation`, `extracted_obligation`, `generated_report` |
| `billing` | AiUsageEvent, ModelPricing, TenantQuota | `ai_usage_event`, `model_pricing`, `tenant_quota` |
| `audit` | AuditEvent | `audit_event` |
| `evaluation` | EvalDataset, EvalQuestion, EvalRun, EvalResult | files + `eval_run`, `eval_result` (separate schema `eval`) |

## 2. Class diagram

```mermaid
classDiagram
    class User { UUID id; Email email; PasswordHash hash; UserStatus status; Instant createdAt }
    class Tenant { UUID id; String name; Slug slug; TenantStatus status; Plan plan }
    class Membership { UUID tenantId; UUID userId; Role role; Instant joinedAt }
    class Invitation { UUID id; UUID tenantId; Email email; Role role; TokenHash token; Instant expiresAt; InvitationStatus status }
    class Document {
      UUID id; UUID tenantId; UUID ownerId; String title; FileName originalName
      MimeType mime; long sizeBytes; Sha256 checksum; Visibility visibility
      DocumentStatus status; int contentVersion; Integer indexedVersion
      FailureCode failureCode; Map metadata; Instant deletedAt
      +reprocess() IngestionJob
      +markDeleted()
      +canBeReadBy(Principal) bool
    }
    class DocumentGrant { UUID documentId; UUID userId; Permission permission }
    class IngestionJob {
      UUID id; UUID documentId; int version; JobType type; JobStatus status
      int attempts; Instant leaseUntil; FailureCode failureCode
      +claim(workerId) bool
      +succeed(); +fail(code); +scheduleRetry(); +supersede()
    }
    class Chunk { UUID id; UUID documentId; int version; int ordinal; String content; int pageStart; int pageEnd; String headingPath; float[1024] embedding; int tokenCount }
    class ChatSession { UUID id; UUID tenantId; UUID userId; String title; Instant updatedAt }
    class ChatMessage { UUID id; UUID sessionId; Role role; String content; boolean grounded; List~Citation~ citations; String promptVersion }
    class Citation { String marker; UUID documentId; UUID chunkId; int pageStart; int pageEnd; String excerpt; Support support }
    class AiUsageEvent { UUID id; UUID tenantId; UUID userId; Feature feature; String modelId; int inputTokens; int outputTokens; long latencyMs; Status status; Money estimatedCost }
    class ModelPricing { String modelId; Money inputPer1k; Money outputPer1k; LocalDate effectiveFrom; String source; LocalDate retrievedAt }
    class AuditEvent { UUID id; UUID tenantId; UUID actorId; String action; String targetType; UUID targetId; Map details; String ip; Instant at }

    User "1" -- "*" Membership
    Tenant "1" -- "*" Membership
    Tenant "1" -- "*" Invitation
    Tenant "1" -- "*" Document
    Document "1" -- "*" DocumentGrant
    Document "1" -- "*" IngestionJob
    Document "1" -- "*" Chunk
    ChatSession "1" -- "*" ChatMessage
    ChatMessage "1" -- "*" Citation
    Tenant "1" -- "*" AiUsageEvent
```

## 3. Enumerations

- `Role`: OWNER, ADMIN, MEMBER
- `Visibility`: TENANT, RESTRICTED
- `DocumentStatus`: UPLOADED, QUEUED, PROCESSING, INDEXED, FAILED, DELETING, DELETED
- `JobType`: INGEST, PURGE
- `JobStatus`: QUEUED, RUNNING, RETRY_SCHEDULED, SUCCEEDED, FAILED, SUPERSEDED
- `FailureCode`: UNSUPPORTED_TYPE, ENCRYPTED, TOO_LARGE, NO_TEXT, EXTRACTION_TIMEOUT, SOURCE_MISSING, RETRIES_EXHAUSTED, INTERNAL
- `Feature` (usage): CHAT, QUERY_REWRITE, EMBED_DOCUMENT, EMBED_QUERY, RERANK, TOOL_COMPARE, TOOL_OBLIGATIONS, TOOL_REPORT, EVALUATION

## 4. Invariants

1. A tenant always has ≥ 1 OWNER (enforced in `MembershipService` with row lock on tenant).
2. Every tenant-scoped row carries `tenant_id`; child rows' `tenant_id` equals the parent's (composite FKs `(tenant_id, document_id)`).
3. `document.indexed_version ≤ document.content_version`.
4. Only chunks with `version = document.indexed_version` are retrievable.
5. At most one non-terminal INGEST job per `(document_id, version)` (unique constraint).
6. A citation may reference only a chunk that was part of the answer's context (validated, stored).
7. Audit events are immutable (DB grants: INSERT/SELECT only).

## 5. Domain events (in-process, Spring `ApplicationEventPublisher`)

| Event | Producer | Consumers |
|---|---|---|
| `DocumentUploaded`, `DocumentReprocessRequested` | document | ingestion (create job + outbox, same tx) |
| `DocumentDeleted` | document | ingestion (purge outbox), audit |
| `DocumentIndexed`, `DocumentFailed` | ingestion (worker) | audit, (P2: notifications) |
| `MembershipChanged` | tenant | audit, access cache eviction |
| `AiUsageRecorded` | rag/agent/ingestion | billing (persist, quota counters) |
| `ToolInvoked` | agent | audit |
