# ADR-0007: Reliable ingestion — transactional outbox, SQS, idempotent job ledger

- Status: Proposed
- Date: 2026-12-08

## Context
Uploads must never be lost or double-indexed. SQS standard queues deliver at least once; workers can crash; Bedrock throttles.

## Decision
- API writes document + `ingestion_job` + `outbox_message` in one transaction; a relay publishes to SQS (`FOR UPDATE SKIP LOCKED`).
- Worker claims jobs with a conditional UPDATE and a 15-minute lease; duplicates/stale messages are acknowledged without work.
- Chunks are written per `(document_id, version)`; a final transaction swaps `indexed_version` and removes old chunks.
- Two-level retry: Resilience4j in-process; message-level exponential backoff via `ChangeMessageVisibility`; DLQ after 5 receives.
- Reconciliation sweeper repairs stuck jobs.
- Own outbox implementation (Spring Modulith's externalization has no SQS adapter).

## Alternatives considered
- Publish to SQS directly after commit: loses messages on crash between commit and send.
- S3 event notifications → SQS: no transactional link to metadata; harder to carry job version; still need dedup.
- SQS FIFO with dedup IDs: 5-minute dedup window only; lower throughput; ledger still required.
- Step Functions: more managed visibility, extra cost and complexity.

## Consequences
+ Effectively-once indexing, crash recovery, observable states.
− More moving parts (relay, sweeper) that need tests.
