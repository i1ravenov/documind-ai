# DocuMind AI

Multi-tenant, AI-powered document intelligence platform: upload PDF/DOCX/TXT, index them automatically,
and ask questions answered with **verifiable citations**; compare contracts, extract obligations,
generate reports, and track AI usage and cost per tenant.

> **Status: Planning (Phase A/B complete, awaiting approval). No application code yet.**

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
