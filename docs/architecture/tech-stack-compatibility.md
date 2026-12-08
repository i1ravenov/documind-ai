# Technology Stack & Compatibility Assessment

Status: **Proposed** · Verified: 2026-12-08 · Owner: Architecture

This document records the version baseline and the evidence behind it.

## 0. DM-001 results (2026-12-08) — pinned and verified by tests

`./mvnw verify` on Temurin 25.0.3: 14 tests green (Flyway + pgvector, API and worker context
startup, Bedrock beans, Spring Cloud AWS beans, springdoc, Resilience4j retry via AOP, Bucket4j,
Tika PDF/DOCX/TXT extraction).

| Component | Pinned / resolved | How it was chosen |
|---|---|---|
| Spring Boot | **4.1.3** (2026-11-19) | Latest 4.1 patch. **Boot 4.2.0 GA'd 2026-11-19** — not adopted yet (ADR-0002: evaluate first). |
| Spring AI | **2.0.3** (2026-11-20) | Its own build uses Boot 4.1.3. **Spring AI 2.1.0 GA'd 2026-11-20 on Boot 4.2.0** — candidate upgrade together with Boot 4.2. |
| Spring Framework / Security | 7.0.11 / 7.1.3 | Managed by Boot |
| Hibernate ORM | 7.4.15.Final | Managed |
| Flyway | **12.4.0** (+ `flyway-database-postgresql`) | Managed (docs previously said 11.x) |
| Jackson | 3.1.8 (`tools.jackson`) + 2.21.8 transitive | Jackson 2 only via springdoc → swagger-core (API module); no Jackson 3 build of swagger-core exists (2.2.56 still on Jackson 2.22). Our code is Jackson 3 only, enforced by enforcer + ArchUnit (ADR-0013). |
| Spring Cloud AWS | 4.2.2 (AWS SDK 2.57.0) | Context starts with Boot 4.1.3; SqsTemplate/S3Client beans created |
| springdoc-openapi | **3.1.1** | 3.1.x builds on Boot 4.1; 3.2.x builds on Boot 4.2 |
| Resilience4j | **2.4.0 `resilience4j-spring-boot4`** | Boot 4 starter now exists (risk R1 closed). Not in `resilience4j-bom` → version managed explicitly. |
| Bucket4j | 8.23.0 (`bucket4j_jdk17-core`) | |
| Apache Tika | **3.4.0**, modules `pdf`, `microsoft`, `text` only | Tika 4.x exists (4.2.0); major upgrade, evaluate separately. Standard package avoided to keep the worker jar smaller. PDFBox 3.0.8, POI 5.5.1. |
| PostgreSQL JDBC | 42.7.14 | |
| Testcontainers | 2.0.5 (`testcontainers-postgresql`, `org.testcontainers.postgresql.PostgreSQLContainer`) | |
| pgvector image | `pgvector/pgvector:pg17` → PostgreSQL 17.12, **pgvector 1.0.0** | Test asserts ≥ 0.8 and runs an HNSW + iterative-scan query. Verify the RDS-offered version in DM-040. |
| google-java-format | 1.35.0 via Spotless 3.12.0 | **1.37.0 fails under Spotless** (missing commonmark at runtime). |

Findings that changed configuration:
1. **Two embedding auto-configs activate by default** (Titan and Cohere both `matchIfMissing=true`) → `spring.ai.model.embedding=bedrock-titan` is mandatory; a test asserts exactly one `EmbeddingModel`.
2. **Titan `input-type` defaults to `image`** in Spring AI 2.0.3 → set `spring.ai.bedrock.titan.embedding.input-type=text`.
3. Titan V2 dimensions/normalization are not exposed as properties; Titan V2 defaults (1024, normalized) match the schema.
4. Enforcer `dependencyConvergence` found 3 conflicts (antlr4-runtime, commons-io, swagger-annotations) → pinned to the highest version in the parent POM.
5. Boot 4 module/package moves used in tests: `spring-boot-starter-webmvc`, `-aspectj` (no `-aop`), `-webmvc-test`, `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`; AOP auto-config is still `org.springframework.boot.autoconfigure.aop.AopAutoConfiguration`.
6. **Colima users**: Testcontainers' Ryuk needs `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` (see README).
7. Jar sizes: API ≈ 98 MB, worker ≈ 137 MB (Tika). Revisit with layered images in DM-042.

## 1. Version baseline (planning, superseded in detail by §0)

| Component | Proposed version | Status | Evidence / notes |
|---|---|---|---|
| Java | **25 (LTS)**, Eclipse Temurin | OK | Spring Boot 4.0.x docs list compatibility "up to and including Java 25". Local machine currently has JDK 22 → install Temurin 25 (`sdk install java 25-tem`). |
| Spring Boot | **4.1.x** (4.1.2 latest as of 2026-10-23) | OK | 4.1.0 GA 2026-06-10. Spring AI 2.0.x supports Boot 4.0.x and 4.1.x. Do **not** jump to a 4.2 line until Spring AI declares support. |
| Spring Framework | 7.0.x (managed by Boot) | OK | |
| Spring AI | **2.0.x** (2.0.2 latest stable) | OK | 2.0.0 GA 2026-06-12, 2.0.1 (2026-08) included CVE fixes, 2.0.2 (2026-10-23). 2.1 is RC — not yet stable. Breaking vs 1.x: Jackson 3, immutable provider options (no setters). |
| Spring AI Bedrock | `spring-ai-starter-model-bedrock-converse` (chat), `spring-ai-starter-model-bedrock` (Titan embeddings) | OK | All Bedrock chat in Spring AI goes through the Converse API. Inference-profile IDs (`eu.…`) are accepted as model IDs. |
| Spring Security | 7.x (managed) | OK | OAuth2 Resource Server (JWT) for self-issued tokens. |
| Hibernate ORM | 7.x (managed) | OK | Vector column handled via JDBC, not JPA (see ADR-0004). |
| Flyway | 11.x (managed) + `flyway-database-postgresql` | OK | PostgreSQL support lives in a separate module since Flyway 10. |
| Spring Cloud AWS | **4.x** (4.2.x latest seen) | OK | 4.0.0 is fully compatible with Boot 4 / Framework 7; Jackson 3 supported since 4.0.0-RC1. Used for `@SqsListener`, `SqsTemplate`, S3. |
| AWS SDK for Java | v2 (via Spring Cloud AWS BOM) | OK | |
| Resilience4j | 2.3+ (`resilience4j-spring-boot3` → verify a Boot 4 compatible artifact) | **VERIFY** | If no Boot-4 starter exists, use core Resilience4j modules with explicit `@Bean` config (no auto-config). Fallback: Spring Framework 7 built-in `@Retryable` / `@ConcurrencyLimit` (resilience features added to core in 7.0). |
| Apache Tika | 3.x (`tika-core` + `tika-parsers-standard-package`) | OK | Large dependency tree; isolate in the worker module only. |
| PostgreSQL | **17** (RDS) / `pgvector/pgvector:pg17` locally | OK | |
| pgvector | **0.8.x** | OK | Needed for HNSW iterative index scans (`hnsw.iterative_scan`) — important when filtering by tenant/ACL. Verify the exact version RDS offers for the chosen PG minor. |
| Testcontainers | 2.x (managed by Boot 4) | OK | Artifact names changed in 2.x (`testcontainers-postgresql`, etc.). |
| AWS emulator | **moto server** (Apache-2.0) | Decision | LocalStack requires an auth token since 2026.03.0 (single image). See ADR-0009. |
| Rate limiting | Bucket4j 8.x (core + Caffeine) | OK | Single API task → in-memory buckets are sufficient initially. |
| Spring Modulith | 2.x — **test scope only** (optional) | Decision | Used for module-boundary verification. Its outbox has no SQS externalizer → we implement our own outbox (ADR-0007). |
| AWS CDK | v2 (`aws-cdk-lib`), **Java** | OK | CLI 2.1147 installed locally. |
| Node / React | Node 22 LTS, React 19, TypeScript 5.x, Vite | OK | |
| Docker base image | `eclipse-temurin:25-jre` (arm64 for Graviton Fargate) | OK | |

## 2. Known incompatibilities and traps

1. **Spring AI 1.x ⇄ Boot 4** — incompatible. Tutorials/blogs for 1.x will not compile (setter-based options, Jackson 2).
2. **Jackson 3** — Boot 4 defaults to Jackson 3 (`tools.jackson.*`). Any library pinned to Jackson 2 needs the `spring-boot-jackson2` bridge. Check Spring Cloud AWS, Bucket4j, Resilience4j.
3. **Resilience4j Boot starter** naming is Boot-3 era; validate before use (DM-001 acceptance criterion).
4. **Spring AI `PgVectorStore`** owns its own table layout and filter DSL; it does not fit RLS + ACL joins + hybrid search → custom repository (ADR-0004).
5. **Titan Text Embeddings V2** accepts one input per `InvokeModel` call (no batching on on-demand) → embedding throughput is bound by per-account TPS/TPM quotas in eu-north-1. Must be rate-limited client-side.
6. **Tika on Java 25** — Tika 3.x runs on Java 11+; verify no `--add-opens` issues with PDFBox/POI in a smoke test.
7. **LocalStack** now needs an auth token (free Hobby tier requires an account). Avoided by default.

## 3. Amazon Bedrock availability in eu-north-1 (Stockholm)

Source: AWS Bedrock User Guide, "Regional availability by models" and model cards, read 2026-12-08.

| Need | Model | Access from eu-north-1 | Model / profile ID |
|---|---|---|---|
| Embeddings | **Amazon Titan Text Embeddings V2** | **In-region** | `amazon.titan-embed-text-v2:0` (1024/512/256 dims) |
| Embeddings (alt) | Cohere Embed v4 | EU geo / Global profile only | verify |
| Embeddings | Nova Multimodal Embeddings | **Not available** (us-east-1 only) | — |
| Chat default | **Claude Haiku 5.5** | EU geo profile (no in-region) | `eu.anthropic.claude-haiku-5-5` (verified on model card) |
| Chat "quality" | **Claude Sonnet 5.5** | EU geo profile (no in-region) | `eu.anthropic.claude-sonnet-5-5` (**verify** via `GetInferenceProfile`) |
| Chat budget/fallback | Amazon Nova Lite | **In-region** | verify ID |
| Chat (alt) | Nova Micro / Pro / Nova 2 Lite | EU geo profile | verify |
| Re-ranking | Amazon Rerank, Cohere Rerank 3.5 | **Not available in eu-north-1** | Rerank is available in eu-central-1 — optional cross-region call, or LLM-based rerank |

EU geo profile for Claude Haiku 5.5 called from eu-north-1 routes to: eu-central-1, eu-north-1,
eu-south-1, eu-south-2, eu-west-1, eu-west-3. **Data stays in the EU**; Global profiles are
explicitly **not** used (data could leave the EU).

Already end-of-life or near EOL (do not use): Claude Sonnet 4 (EOL 2026-10-14), Claude 3.7 Sonnet
(EOL 2026-07-30); Sonnet 4.5 EOL 2027-04-08; Opus 4.5 EOL 2027-05-23.

**Implication:** all model IDs are configuration (`DOCUMIND_AI_CHAT_MODEL`, `DOCUMIND_AI_EMBEDDING_MODEL`),
never constants. Changing the embedding model or dimension requires a re-index (tracked by
`embedding_model` column on chunks).

## 4. Sources

- Spring AI 2.0.0 GA — https://spring.io/blog/2026/06/12/spring-ai-2-0-0-GA-available-now/
- Spring AI 2.0.1 — https://spring.io/blog/2026/08/21/spring-ai-2-0-1-available-now
- Spring AI 2.1.0-RC1 and 2.0.2 — https://spring.io/blog/2026/10/23/spring-ai-2-1-0-RC1-available-now/
- Spring Boot 4.1.2 — https://spring.io/blog/2026/10/23/spring-boot-4-1-2-available-now/
- Spring Boot 4.0 system requirements — https://docs.spring.io/spring-boot/4.0/system-requirements.html
- Spring AI Bedrock Converse — https://docs.spring.io/spring-ai/reference/2.0/api/chat/bedrock-converse.html
- Spring Cloud AWS 4.0.0 — https://newreleases.io/project/github/awspring/spring-cloud-aws/release/v4.0.0
- Bedrock regional availability — https://docs.aws.amazon.com/bedrock/latest/userguide/models-region-compatibility.html
- Bedrock inference profiles — https://docs.aws.amazon.com/bedrock/latest/userguide/inference-profiles-support.html
- LocalStack single image change — https://blog.localstack.cloud/localstack-single-image-next-steps/
- Spring Modulith events — https://docs.spring.io/spring-modulith/reference/2.2/events.html
