# C4 Level 2 — Containers (and Level 3 — API components)

## Containers

```mermaid
C4Container
    title DocuMind AI — Containers

    Person(user, "User")

    System_Boundary(dm, "DocuMind AI (AWS eu-north-1)") {
        Container(spa, "Web App", "React 19, TypeScript, Vite", "SPA served from S3 via CloudFront")
        Container(api, "API Application", "Java 25, Spring Boot 4.1, Spring AI 2.0", "REST + SSE, auth, tenancy, upload, RAG, tools, usage, audit, outbox relay")
        Container(worker, "Document Processing Worker", "Java 25, Spring Boot 4.1, Tika 3", "Consumes SQS, extracts, chunks, embeds, indexes, purges")
        ContainerDb(db, "PostgreSQL 17 + pgvector", "Amazon RDS Single-AZ", "Relational data, chunks + embeddings, FTS, outbox, audit; RLS enabled")
        ContainerDb(s3, "Documents bucket", "Amazon S3", "Original files, SSE, private, versioning off, lifecycle for deleted")
        ContainerQueue(sqs, "Ingestion queue + DLQ", "Amazon SQS", "At-least-once job delivery; DLQ after 5 receives")
    }

    System_Ext(bedrock, "Amazon Bedrock", "Claude Haiku/Sonnet 5.5 (EU profile), Titan Embed V2")

    Rel(user, spa, "Uses", "HTTPS")
    Rel(spa, api, "JSON / SSE", "HTTPS via CloudFront → ALB")
    Rel(api, db, "Reads/writes", "JDBC/TLS")
    Rel(api, s3, "Puts/gets originals", "AWS SDK")
    Rel(api, sqs, "Publishes jobs (outbox relay)", "AWS SDK")
    Rel(api, bedrock, "Converse(Stream), embeddings", "AWS SDK")
    Rel(sqs, worker, "Delivers jobs", "long polling")
    Rel(worker, s3, "Gets originals, deletes on purge", "AWS SDK")
    Rel(worker, db, "Writes chunks/status", "JDBC/TLS")
    Rel(worker, bedrock, "Embeddings", "AWS SDK")
```

## Components — API application

```mermaid
flowchart TB
    subgraph web[Web layer]
        SEC[Security filter chain<br/>JWT resource server]
        TAF[TenantAccessFilter<br/>membership + role]
        RL[RateLimitFilter<br/>Bucket4j]
        CTRL[REST controllers<br/>Auth, Tenant, Member, Document, Chat, Tool, Usage, Audit]
        ADV[GlobalExceptionHandler<br/>ProblemDetail]
    end
    subgraph app[Application services]
        AUTHS[AuthService]
        TENS[TenantService / MembershipService]
        DOCS[DocumentService<br/>upload, delete, reprocess, ACL]
        CHATS[ChatService<br/>sessions, messages]
        RAGS[RagAnswerService]
        RET[RetrievalService<br/>hybrid + ACL filter + rerank]
        AGT[AgentService<br/>Spring AI tools]
        USG[UsageService / QuotaService]
        AUD[AuditService]
    end
    subgraph infra[Infrastructure]
        JPA[JPA repositories]
        VEC[ChunkSearchRepository<br/>JdbcClient + pgvector]
        S3A[DocumentStorage S3]
        OBX[OutboxRelay<br/>scheduled]
        SWP[ReconciliationSweeper]
        AI[Spring AI ChatClient / EmbeddingModel<br/>+ UsageRecordingAdvisor]
        TX[TenantTransactionInterceptor<br/>SET LOCAL app.tenant_id]
    end
    SEC --> TAF --> RL --> CTRL
    CTRL --> AUTHS & TENS & DOCS & CHATS & AGT & USG & AUD
    CHATS --> RAGS --> RET --> VEC
    RAGS --> AI
    AGT --> RET & AI & DOCS
    DOCS --> S3A & JPA
    DOCS -. writes .-> OBX
    USG --> JPA
    JPA & VEC --> TX
```

## Components — Worker

```mermaid
flowchart LR
    L[SqsListener<br/>IngestionMessageHandler] --> CL[JobClaimService<br/>conditional UPDATE + lease]
    CL --> P[IngestionPipeline]
    P --> EX[TextExtractor<br/>Tika, limits, page map]
    P --> CH[Chunker<br/>token-aware, overlap, headings]
    P --> EM[EmbeddingService<br/>rate limiter + retry + CB]
    P --> IX[ChunkIndexWriter<br/>batch insert, version swap]
    L --> PG[PurgeHandler<br/>delete chunks + S3 object]
    P --> ST[JobStatusService<br/>FAILED/RETRY/INDEXED]
```
