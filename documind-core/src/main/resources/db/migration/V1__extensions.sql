-- Extensions required by the schema (docs/architecture/database-schema.md).
-- pgvector >= 0.8 is required for HNSW iterative index scans.
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS citext;
