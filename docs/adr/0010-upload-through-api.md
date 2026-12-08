# ADR-0010: Uploads stream through the API (v1), presigned uploads later

- Status: Proposed
- Date: 2026-12-08

## Context
Files ≤ 20 MB; we want validation (MIME detection, size, quota, checksum) before anything is stored or queued.

## Decision
Multipart upload to the API, streamed to S3 while computing SHA-256 and detecting type from the first bytes. Presigned direct-to-S3 uploads are backlog item DM-055.

## Alternatives considered
- Presigned PUT + confirm endpoint: offloads bandwidth from the API; validation happens after storage; more client complexity.

## Consequences
+ Simple, validated before storage, transactional with metadata.
− API bandwidth and memory pressure on a 1 GB task; mitigated by streaming and concurrency limits on uploads.
