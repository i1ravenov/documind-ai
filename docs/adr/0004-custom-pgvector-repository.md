# ADR-0004: Custom pgvector repository instead of Spring AI PgVectorStore

- Status: Proposed
- Date: 2026-12-08

## Context
Retrieval must filter by tenant and document ACL inside SQL, support hybrid search (FTS + vector), versioned chunks (`indexed_version`), and PostgreSQL RLS. Spring AI's `PgVectorStore` manages its own table and metadata-filter DSL.

## Decision
Own `document_chunk` table (schema in database-schema.md) accessed via `JdbcClient`; Spring AI is used for `EmbeddingModel` and `ChatClient` only. Retrieval results are adapted to Spring AI `Document` objects where advisors need them.

## Alternatives considered
- `PgVectorStore` with tenant in metadata JSON: weaker isolation (JSON filter, no composite FKs/RLS on our terms), no hybrid search, harder versioning.
- Spring AI `QuestionAnswerAdvisor`: convenient, but hides retrieval/citation logic we need to control and evaluate.

## Consequences
+ Full control, testable SQL, isolation in the database.
− More code to maintain (~300 LOC); we forgo automatic vector-store portability.
