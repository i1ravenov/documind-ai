# DocuMind AI

Multi-tenant, AI-powered document intelligence platform: upload PDF/DOCX/TXT, index them automatically,
and ask questions answered with **verifiable citations**; compare contracts, extract obligations,
generate reports, and track AI usage and cost per tenant.

> **Status: Milestone M1 in progress.** DM-001 (project skeleton + dependency compatibility) DM-002 (local environment) and DM-003 (DB roles, RLS tenant isolation), DM-004 (error model, tracing) and DM-005 (registration, JWT login, refresh rotation) done.

## Build

Prerequisites: JDK 25, Docker (for Testcontainers).

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 25)   # macOS; any JDK 25 works
./mvnw verify                                      # unit + integration tests, formatting check
./mvnw spotless:apply                              # format code (google-java-format)
```

**Colima** works out of the box with Maven: the `colima` profile activates automatically when
`~/.colima/default/docker.sock` exists and passes `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock`
to test JVMs (Testcontainers' Ryuk container needs the VM-side socket path). An exported value takes precedence.
When running tests directly from the IDE (not via Maven), add that environment variable to the JUnit run
configuration template.

## Run locally

`compose.yaml` starts PostgreSQL 17 + pgvector and [moto](https://github.com/getmoto/moto) (S3, SQS,
Secrets Manager); a one-shot `aws-bootstrap` container creates the documents bucket and the ingestion queue
with its dead-letter queue (`docker/moto/bootstrap.sh`, idempotent).
`db-bootstrap` gives the database roles a login: the apps connect as `documind_app` (subject to row-level
security), and Flyway migrates as the schema owner `documind`.

```bash
docker compose up -d                       # postgres :15432, moto :4566, bootstrap runs once
./mvnw -DskipTests install                 # build jars
SPRING_PROFILES_ACTIVE=local java -jar documind-api/target/documind-api-0.1.0-SNAPSHOT.jar        # :8080
SPRING_PROFILES_ACTIVE=local java -jar documind-worker/target/documind-worker-0.1.0-SNAPSHOT.jar  # :8081
curl localhost:8080/actuator/health        # {"status":"UP",...}; OpenAPI at /v3/api-docs, UI at /swagger-ui.html
```

- With the `local` profile both apps check at startup that the bucket, queue and DLQ exist and fail with a
  hint if `docker compose up` was not run.
- Postgres is published on host port **15432** to avoid clashing with locally installed PostgreSQL
  servers (5432/5433). Override any default by copying `.env.example` to `.env`; compose reads it
  automatically, and `set -a; source .env; set +a` exports it for the apps.
- **Amazon Bedrock is not emulated.** Nothing calls it yet; once RAG lands, real calls use your own AWS
  credentials and cost money.
- Reset local data: `docker compose down -v` (deletes the Postgres volume and all emulated AWS state).

All settings are environment variables with defaults — see `documind-api/src/main/resources/application.yml`.

## Stack (proposed)

Java 25 · Spring Boot 4.1 · Spring AI 2.0 · Spring Security · JPA/Hibernate 7 · Flyway · PostgreSQL 17 + pgvector ·
Apache Tika · Amazon Bedrock (Claude via EU inference profiles, Titan Text Embeddings V2) · S3 · SQS + DLQ ·
ECS Fargate · RDS · CloudFront + ALB · AWS CDK (Java) · React + TypeScript · GitHub Actions.

## Documentation

| Area | Document |
|---|---|
| Product | [PRD](docs/product/prd.md) |
| Architecture | [System overview](docs/architecture/system-overview.md) · [C4 context](docs/architecture/c4-context.md) · [C4 containers/components](docs/architecture/c4-container.md) |
| Design | [Domain model](docs/architecture/domain-model.md) · [Database schema](docs/architecture/database-schema.md) · [Ingestion pipeline](docs/architecture/ingestion-pipeline.md) · [RAG pipeline](docs/architecture/rag-pipeline.md) |
| Compatibility | [Tech stack & Bedrock availability](docs/architecture/tech-stack-compatibility.md) |
| API | [OpenAPI spec](docs/api/openapi.yaml) |
| AWS | [Infrastructure](docs/architecture/aws-infrastructure.md) · [Cost estimate](docs/cost/aws-cost-estimation.md) |
| Security | [Threat model](docs/security/threat-model.md) |
| Quality | [Evaluation methodology](docs/evaluation/evaluation-methodology.md) |
| Operations | [Runbook](docs/operations/runbook.md) |
| Planning | [Roadmap & milestone DoD](docs/planning/roadmap.md) · [Backlog](docs/planning/backlog.md) |
| Decisions | [ADRs](docs/adr/) |

## Planned repository layout

```
documind-common/   documind-core/   documind-api/   documind-worker/   documind-eval/
frontend/          infra/           docker/         docs/              .github/workflows/
```
