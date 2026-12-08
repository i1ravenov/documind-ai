# Reliable Asynchronous Ingestion

Status: **Proposed** · Related: ADR-0007, ADR-0012

## 1. Guarantees

| Guarantee | Mechanism |
|---|---|
| No upload is lost between DB and queue | **Transactional outbox**: document, job and outbox row committed atomically; relay publishes later. |
| At-least-once delivery | SQS standard queue; message deleted only after the job reaches a terminal or rescheduled state. |
| Effectively-once indexing | **Job ledger** with conditional claim + lease; chunks are written per `(document_id, version)`; version swap is a single transaction. |
| Crash recovery | Lease expiry (`lease_until`) + SQS visibility timeout + reconciliation sweeper. |
| Poison isolation | `maxReceiveCount = 5` → DLQ; CloudWatch alarm on DLQ depth > 0. |
| Safe deletion | Soft delete hides immediately (RLS/view filters `deleted_at IS NULL`); purge job removes chunks and S3 object; worker re-checks deletion before committing. |
| Reprocessing without downtime | New version indexed side by side; queries read only `indexed_version`; old chunks removed after swap. |

## 2. Message contract

Queue: `documind-ingestion` (standard). DLQ: `documind-ingestion-dlq` (14-day retention).

```json
{
  "messageId": "0b8c…",          // = outbox_message.id (UUIDv7)
  "type": "INGEST_DOCUMENT",      // or PURGE_DOCUMENT
  "schemaVersion": 1,
  "tenantId": "…", "documentId": "…", "jobId": "…", "version": 3,
  "occurredAt": "2026-12-08T10:00:00Z",
  "traceId": "…"
}
```

The message carries **identifiers only** — never document content or S3 URLs. The queue policy only
allows `sqs:SendMessage` from the API task role, so the worker can trust `tenantId`, but it still
verifies that `(tenantId, documentId, jobId)` match in the database.

## 3. Job state machine

```mermaid
stateDiagram-v2
    [*] --> QUEUED: upload / reprocess (same tx as outbox)
    QUEUED --> RUNNING: claim (conditional UPDATE, lease 15 min)
    RUNNING --> SUCCEEDED: chunks written + version swap
    RUNNING --> RETRY_SCHEDULED: transient error (throttle, timeout, 5xx)
    RETRY_SCHEDULED --> RUNNING: redelivery after backoff
    RUNNING --> FAILED: permanent error OR attempts ≥ 5
    RUNNING --> SUPERSEDED: newer version exists / document deleted
    RUNNING --> RUNNING: lease expired → re-claimed (crash recovery)
    SUCCEEDED --> [*]
    FAILED --> [*]
    SUPERSEDED --> [*]
```

Claim query (idempotency core):

```sql
UPDATE ingestion_job
   SET status = 'RUNNING', attempts = attempts + 1,
       lease_until = now() + interval '15 minutes', worker_id = :workerId, started_at = now()
 WHERE id = :jobId AND tenant_id = :tenantId
   AND (status IN ('QUEUED','RETRY_SCHEDULED')
        OR (status = 'RUNNING' AND lease_until < now()))
RETURNING id, document_id, version, attempts;
```

0 rows ⇒ duplicate or stale message ⇒ delete message, log `ingestion.duplicate_message`, increment metric.

## 4. Processing steps and limits

| Step | Details | Limits / failure class |
|---|---|---|
| Download | S3 `GetObject` to a temp file (not memory). | Missing object ⇒ permanent `SOURCE_MISSING`. |
| Detect & validate | Tika `detect`, re-check MIME vs. allowed list; reject encrypted PDFs, macro-enabled DOCX. | permanent `UNSUPPORTED_TYPE`, `ENCRYPTED`. |
| Extract | Tika `AutoDetectParser` with `BodyContentHandler` write limit, per-page boundaries (PDF `<div class="page">`), timeout via executor. | 5 M chars, 500 pages, 120 s ⇒ permanent `TOO_LARGE`/`EXTRACTION_TIMEOUT`. Empty text ⇒ `NO_TEXT` (likely scanned; OCR is P2). |
| Normalize | Unicode NFKC, whitespace collapse, strip control chars, language detection (Tika). | — |
| Chunk | Recursive splitter on headings → paragraphs → sentences; target 500 tokens, 15% overlap; keep `page_start/page_end`, `heading_path`, char offsets. | Max 5,000 chunks/document. |
| Embed | Titan V2, 1024 dims, normalized; client-side rate limiter (configurable TPS); Resilience4j retry (3×, exp. backoff 1s→8s + jitter) + circuit breaker. | Throttling/timeouts ⇒ transient. |
| Persist | Batch insert into `document_chunk` with `version = job.version` (JDBC batch of 100). | DB errors ⇒ transient. |
| Swap | One tx: lock document row `FOR UPDATE`; if `deleted_at` set or `content_version > job.version` ⇒ SUPERSEDED (delete own chunks); else set `indexed_version`, status `INDEXED`, delete chunks with other versions; job SUCCEEDED; audit + usage events. | — |

## 5. Retry and backoff

Two layers, deliberately separated:

1. **In-process** (seconds): Resilience4j retry around single Bedrock calls — handles brief throttling without re-running extraction.
2. **Message-level** (minutes): on a transient job failure the handler sets `RETRY_SCHEDULED`, calls
   `ChangeMessageVisibility` with `min(30s × 4^(attempt-1), 12h)` + jitter (30 s, 2 min, 8 min, 32 min) and does **not** delete the message.
   After the 5th receive SQS moves it to the DLQ; the sweeper marks the job `FAILED (RETRIES_EXHAUSTED)`.

Permanent failures: job `FAILED`, document `FAILED` with `failure_code` + safe message, message deleted (never DLQ'd — DLQ is reserved for unexpected failures).

## 6. Reconciliation sweeper (API, every 2 min, ShedLock-free via `FOR UPDATE SKIP LOCKED`)

- `outbox_message` unsent for > 1 min ⇒ relay retries (with backoff column `next_attempt_at`).
- `ingestion_job` `QUEUED` for > 15 min with no outbox pending ⇒ re-enqueue (new outbox row).
- `ingestion_job` `RUNNING` with `lease_until < now() - 5 min` ⇒ re-enqueue.
- `attempts ≥ 5` and not terminal ⇒ `FAILED`.
- Documents `DELETING` with no purge job ⇒ enqueue purge.

## 7. Deletion

1. API: `deleted_at = now()`, status `DELETING`, outbox `PURGE_DOCUMENT` (same tx). Retrieval excludes immediately.
2. Worker purge: delete `document_chunk` rows (batched), delete all S3 object versions under the document prefix, status `DELETED`, keep the metadata row (tombstone) for audit; hard-delete metadata after 30 days (scheduled).
3. If an ingestion job is mid-flight, its swap step sees `deleted_at` and discards its chunks.

## 8. Worker scaling (scale-to-zero)

ECS service desired count 0–1. Application Auto Scaling step policy on
`ApproximateNumberOfMessagesVisible + ApproximateNumberOfMessagesNotVisible`:
`> 0` for 1 min ⇒ 1 task; `= 0` for 15 min ⇒ 0 tasks. Cold start (image pull + JVM) ≈ 60–120 s
(measure; consider CDS/AOT cache from Java 25 to cut startup). Graceful shutdown: stop polling,
finish in-flight job within `stopTimeout` (120 s); if killed, the lease expires and the job is reclaimed.

## 9. Tests required (see backlog DM-018..DM-022)

- Same message delivered twice concurrently ⇒ exactly one chunk set.
- Worker killed after inserting chunks but before swap ⇒ re-run produces a single version, no duplicates.
- Bedrock throttling ⇒ retry then success; persistent throttling ⇒ RETRY_SCHEDULED with visibility change.
- Corrupt / encrypted / empty PDF ⇒ FAILED with correct code, message deleted, no DLQ.
- Reprocess during in-flight job ⇒ old job SUPERSEDED.
- Delete during processing ⇒ no chunks remain, S3 object removed.
- Outbox relay crash between send and mark-sent ⇒ duplicate message handled idempotently.
