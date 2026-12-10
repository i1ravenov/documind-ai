# Operations Runbook

Status: **Skeleton** — procedures are filled in as features land (M2: ingestion, M5: AWS).

## Local development

```bash
docker compose up -d                                   # postgres+pgvector :15432, moto (S3/SQS/Secrets) :4566, bootstrap
./mvnw -pl documind-api spring-boot:run -Dspring-boot.run.profiles=local      # :8080
./mvnw -pl documind-worker spring-boot:run -Dspring-boot.run.profiles=local   # :8081
docker compose logs aws-bootstrap                      # what the bootstrap created
docker compose down -v                                 # reset: deletes local DB volume and emulated AWS state
```
Troubleshooting:
- `password authentication failed for user "documind_app"` → `db-bootstrap` has not run, or `DOCUMIND_DB_PASSWORD`
  differs from the one it set: `docker compose up -d` (re-runs it), then `docker compose logs db-bootstrap`.
- Queries return no rows although data exists → no `TenantContext` was bound for that transaction; row-level
  security fails closed by design (ADR-0005).
- `password authentication failed for user "documind"` → another PostgreSQL owns the host port.
  Check with `lsof -nP -iTCP:15432 -sTCP:LISTEN` and change `DOCUMIND_DB_PORT` in `.env`.
- `Local AWS resources not reachable` at startup → moto not running or bootstrap failed: `docker compose up -d`,
  then `docker compose logs aws-bootstrap`.

Bedrock is not emulated: real calls use your AWS profile. A deterministic fake AI provider for offline
development is planned (`DOCUMIND_AI_PROVIDER=fake`, not implemented yet).

## Alarms and first response

| Alarm | Meaning | First response |
|---|---|---|
| `IngestionDLQNotEmpty` | Unexpected processing failures | Inspect DLQ message → find job by `jobId` → check worker logs by `traceId`; fix; redrive (`aws sqs start-message-move-task`) |
| `IngestionQueueAge > 15 min` | Worker not consuming | Check worker service desired/running count, autoscaling alarm state, task stop reasons |
| `ApiHealthCheckFailing` | ALB targets unhealthy | ECS events, last deployment, `/actuator/health` details, DB connectivity |
| `Api5xxRate > 2%` | Errors | Logs filtered by `level=ERROR`, recent deploy → rollback |
| `BedrockThrottling` | Provider throttling | Check quotas; lower worker embedding TPS; enable fallback model |
| `RdsCpu > 80% / FreeStorage < 2 GB` | DB pressure | Slow query log, HNSW params, storage autoscaling |
| `BudgetThreshold` | Spend alert | Usage dashboard by tenant/feature; kill switch `DOCUMIND_AI_ENABLED=false` |

## Procedures (to be completed)

- Redrive DLQ safely (M2)
- Reprocess all documents after embedding model change (M3)
- Rotate JWT signing key (M1)
- Rotate DB credentials (M5)
- Restore RDS from snapshot (M5)
- Tear down / bring up dev environment (M5)
- Handle tenant data deletion request (M4)
