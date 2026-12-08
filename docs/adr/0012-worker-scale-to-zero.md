# ADR-0012: Worker scale-to-zero on ECS Fargate driven by SQS depth

- Status: Proposed
- Date: 2026-12-08

## Decision
Worker ECS service with desired count 0–1; Application Auto Scaling step policies on CloudWatch alarms for SQS `ApproximateNumberOfMessagesVisible + NotVisible` (> 0 for 1 min → 1; = 0 for 15 min → 0).

## Alternatives considered
- Always-on worker: +~$30/month for 1 vCPU/2 GB.
- AWS Lambda for ingestion: 15-min limit, Tika cold starts, 10 GB memory cap OK, but splits the codebase's runtime model; possible future option.
- AWS Batch: overkill.

## Consequences
+ ~$2–5/month worker cost. − 1–2 minute cold start for the first document after idle; mitigated by lease/visibility settings and Java AOT cache.
