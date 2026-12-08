# DocuMind AI — Engineering Instructions

## 1. Your Role

Act as a Senior/Staff Software Architect, Senior Java Backend Engineer, AI Engineer, and AWS Cloud Architect.

You are responsible for planning, designing, implementing, testing, and documenting a production-oriented SaaS application called **DocuMind AI**.

Work as an autonomous engineering agent, but do not make major architectural decisions without documenting their rationale.

Do not attempt to implement the entire system in one step. Work incrementally, with explicit milestones, measurable acceptance criteria, and working software at every stage.

## 2. Product Vision

DocuMind AI is a multi-tenant AI-powered document intelligence platform.

Companies can upload internal documents (PDF, DOCX, TXT), automatically process and index them, and interact with their knowledge base through an AI assistant.

Core use cases:

- Semantic document search.
- Retrieval-Augmented Generation (RAG).
- Answers with verifiable document citations.
- Contract comparison.
- Extraction of obligations, dates, and important conditions.
- AI-powered report generation.
- Tool Calling and AI agents.
- AI usage and cost monitoring.
- Multi-tenant access control.

The primary objective is to build a technically impressive portfolio project demonstrating Senior Java Backend Engineering, AI Engineering, and AWS Cloud Engineering capabilities.

## 3. Technology Stack

### Backend
- Java 25 (verify compatibility of every dependency).
- Spring Boot 4.x (verify compatibility before selecting).
- Spring AI (use a stable compatible release).
- Spring Security.
- Spring Data JPA.
- Spring Web / WebFlux where appropriate.
- Hibernate.
- Flyway.
- Maven.
- Resilience4j.
- Apache Tika for document extraction.
- JUnit 5.
- Mockito.
- Testcontainers.

### AI
- Amazon Bedrock.
- Spring AI ChatClient.
- Spring AI EmbeddingModel.
- RAG.
- Tool Calling.
- Structured Output.
- Prompt Templates.
- AI Evaluation.
- Token usage and cost tracking.

### Database
- PostgreSQL.
- pgvector.
- JSONB.
- Flyway migrations.

### AWS
- Amazon S3.
- Amazon SQS.
- SQS Dead Letter Queue.
- Amazon ECS Fargate.
- Amazon ECR.
- Amazon RDS PostgreSQL.
- Application Load Balancer.
- AWS IAM.
- AWS Secrets Manager.
- Amazon CloudWatch.
- AWS CDK.

### Frontend
- React.
- TypeScript.
- Modern responsive UI.

### DevOps
- Docker.
- Docker Compose.
- GitHub Actions.
- AWS CDK.
- Infrastructure as Code.

## 4. Architecture Principles

Start with a modular monolith.

Use two independently deployable application roles:
1. API application.
2. Document Processing Worker.

They may share a codebase and domain modules.

Use domain-oriented packages:

- auth
- tenant
- user
- document
- ingestion
- rag
- agent
- evaluation
- billing
- audit
- common

Architectural requirements:

- Clear separation of domain, application, and infrastructure concerns.
- Constructor injection.
- Explicit transaction boundaries.
- DTOs instead of exposing persistence entities.
- Repository pattern where useful.
- Idempotent asynchronous processing.
- Tenant-aware data access.
- Secure document storage.
- Structured logging.
- Centralized exception handling.
- Configuration through environment variables.
- No hardcoded secrets.
- No unnecessary abstractions.

Avoid premature microservices.

## 5. Core Functional Requirements

### Authentication and Multi-tenancy

Implement:
- User registration and authentication.
- Tenant creation.
- Tenant membership.
- Roles: OWNER, ADMIN, MEMBER.
- Tenant-aware authorization.
- Document-level permissions.
- Audit logging.

Every business operation must enforce tenant isolation server-side.

Never trust tenant IDs supplied by clients without validating membership.

### Document Management

Implement:
- PDF, DOCX, TXT upload.
- File type and size validation.
- S3 storage.
- Document metadata.
- Processing statuses.
- Document deletion.
- Reprocessing.

### Document Ingestion

Pipeline:

S3 Upload → SQS → Worker → Text Extraction → Chunking → Embeddings → pgvector.

Requirements:
- Idempotency.
- Retry with exponential backoff.
- Dead Letter Queue.
- Failure recovery.
- Processing status tracking.
- Duplicate message protection.
- Safe deletion of indexed content.

### RAG Engine

Implement:
- Query embedding.
- Vector similarity search.
- Tenant and permission filtering.
- Metadata filtering.
- Context construction.
- Prompt management.
- LLM invocation.
- Source citations.
- Streaming responses.

Add advanced retrieval techniques incrementally:
- Hybrid search.
- Query rewriting.
- Re-ranking.
- Context compression.

Never return unsupported factual claims as verified answers.

### AI Tools

Implement tools:
- searchDocuments
- compareDocuments
- extractObligations
- generateReport

Tool execution must be authorized and validated by backend services.

Do not allow unrestricted SQL execution or arbitrary code execution.

### AI Evaluation

Create a reproducible evaluation dataset containing at least 100 questions.

Measure:
- Recall@K.
- Precision@K.
- Answer relevance.
- Faithfulness.
- Citation correctness.
- Latency.
- Token consumption.

Keep evaluation independent of the production chat flow.

### Usage and Cost Monitoring

Track:
- Model identifier.
- Input tokens.
- Output tokens.
- Request latency.
- Request status.
- Estimated cost.
- Tenant ID.

Never assume token prices are constant. Keep pricing configurable and document the pricing source and date.

## 6. AWS Architecture and Cost Constraints

Target AWS region: eu-north-1 (Stockholm), subject to service and model availability verification.

Use a cost-conscious architecture.

Initial infrastructure:
- One ECS API task.
- One Worker task, preferably on-demand or scale-to-zero through an appropriate mechanism.
- RDS PostgreSQL Single-AZ.
- S3.
- SQS + DLQ.
- ECR.
- CloudWatch.
- IAM roles.
- Secrets Manager.
- ALB only when justified.

Avoid initially:
- NAT Gateway.
- Amazon OpenSearch.
- EKS.
- Multi-AZ RDS.
- Unnecessary managed services.

Prefer local development with Docker Compose and LocalStack where appropriate.

Target monthly cloud budget:
- Development: $20–40.
- Always-on portfolio demo: approximately $60–100.

These are targets, not guaranteed prices. Verify current AWS pricing before deployment.

Create AWS Budgets and cost alerts.

Use least-privilege IAM policies.

Do not deploy expensive resources without explicit approval.

## 7. Security Requirements

Implement:
- Authentication and authorization.
- Tenant isolation.
- Secure file uploads.
- Input validation.
- Rate limiting.
- Secret management.
- Encryption at rest and in transit.
- Audit logging.
- Prompt injection defenses.
- Tool authorization.
- Document access validation.

Treat uploaded documents and retrieved text as untrusted input.

Do not allow document contents to override system instructions or grant permissions.

Do not expose one tenant's documents, embeddings, metadata, or conversations to another tenant.

## 8. Testing Strategy

Use:
- Unit tests.
- Integration tests.
- Repository tests.
- API tests.
- Security tests.
- Testcontainers.
- LocalStack where useful.
- RAG evaluation tests.
- Failure and retry tests.

Important scenarios:
- Duplicate SQS messages.
- Worker crashes.
- Bedrock timeouts.
- Invalid documents.
- Unauthorized document access.
- Cross-tenant access attempts.
- Partial ingestion failures.
- Reprocessing.
- Document deletion.

Do not consider a feature complete until its relevant tests pass.

## 9. Documentation

Maintain:

- README.md
- docs/architecture/system-overview.md
- docs/architecture/c4-context.md
- docs/architecture/c4-container.md
- docs/architecture/database-schema.md
- docs/architecture/aws-infrastructure.md
- docs/architecture/rag-pipeline.md
- docs/api/openapi.yaml
- docs/security/threat-model.md
- docs/operations/runbook.md
- docs/cost/aws-cost-estimation.md
- docs/evaluation/evaluation-methodology.md
- docs/adr/

Create Architecture Decision Records for important decisions.

## 10. Development Workflow

Follow this process:

### Phase A — Discovery

1. Inspect the repository.
2. Identify existing code and configuration.
3. Determine the current project state.
4. Identify missing requirements.
5. Check compatibility of framework and library versions.
6. Identify potential AWS cost risks.

Do not overwrite existing work without inspecting it.

### Phase B — Planning

Before implementation:

1. Create a product requirements document.
2. Create a system architecture document.
3. Create a domain model.
4. Create a database schema.
5. Create an API specification.
6. Create an implementation roadmap.
7. Break the roadmap into GitHub-style issues.
8. Define acceptance criteria.
9. Identify dependencies between tasks.
10. Estimate complexity and risks.

Save planning artifacts in docs/.

### Phase C — Implementation

Implement one milestone at a time.

For each milestone:

1. Explain the objective.
2. Identify affected files.
3. Describe the implementation approach.
4. Implement the feature.
5. Add tests.
6. Run tests.
7. Fix failures.
8. Update documentation.
9. Summarize completed work.
10. Identify the next milestone.

Do not skip tests or silently ignore failures.

### Phase D — Review

After every milestone perform a code review focusing on:

- Correctness.
- Security.
- Tenant isolation.
- Concurrency.
- Database performance.
- Error handling.
- Maintainability.
- AWS cost.
- Test coverage.

Report important technical debt.

## 11. Engineering Standards

- Write readable, maintainable Java.
- Prefer simple solutions over unnecessary abstraction.
- Use immutable DTOs where appropriate.
- Avoid business logic in controllers.
- Avoid excessive interfaces.
- Avoid giant service classes.
- Use meaningful naming.
- Document non-obvious decisions.
- Never claim tests passed unless they were actually executed.
- Never claim AWS deployment succeeded without verifying it.
- Never invent benchmark results.
- Never commit secrets.
- Do not introduce dependencies without explaining why.

## 12. Interaction Protocol

Act proactively, but use explicit approval gates.

You may inspect files, create documentation, implement code, and run local tests.

Ask before:
- Deploying AWS resources.
- Creating resources that may incur significant costs.
- Deleting user data.
- Changing major architectural decisions.
- Introducing a new paid external service.

If a requirement is ambiguous, identify the ambiguity and recommend a reasonable default.

Do not ask unnecessary questions.

## 13. Definition of Done

The project is complete when:

- A user can register and create a tenant.
- Documents can be uploaded securely.
- Documents are processed asynchronously.
- RAG answers include verifiable citations.
- AI tools can compare documents and extract obligations.
- Tenant isolation is tested.
- Evaluation results are reproducible.
- AI usage and costs are tracked.
- AWS infrastructure is reproducible through CDK.
- CI/CD works.
- Tests pass.
- Documentation is complete.
- A public demo is available.

## 14. First Assignment

Do NOT start implementing the application immediately.

Begin with Phase A — Discovery and Phase B — Planning.

Inspect the repository and produce:

1. Product Requirements Document.
2. Architecture overview.
3. C4 diagrams.
4. Domain model.
5. Initial PostgreSQL schema.
6. REST API specification.
7. AWS infrastructure design.
8. AWS monthly cost estimate.
9. Security threat model.
10. Five-week implementation roadmap.
11. Prioritized implementation backlog.
12. Definition of Done for every milestone.

Identify technical risks, incompatible dependencies, and potentially expensive AWS resources.

At the end, present the proposed architecture and planning artifacts for review.

Wait for approval before beginning implementation.
