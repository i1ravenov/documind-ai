# Operations Runbook

Status: **Skeleton** — procedures are filled in as features land (M2: ingestion, M5: AWS).

## Local development

```bash
docker compose -f docker/compose.yaml up -d      # postgres+pgvector, moto (S3/SQS/Secrets)
./mvnw -pl documind-api spring-boot:run -Dspring-boot.run.profiles=local
./mvnw -pl documind-worker spring-boot:run -Dspring-boot.run.profiles=local
```
Bedrock: either real (AWS profile with Bedrock access, `DOCUMIND_AI_PROVIDER=bedrock`) or stubbed (`DOCUMIND_AI_PROVIDER=fake`, deterministic embeddings and canned answers).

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
