# ADR-0001: Modular monolith with two deployable roles (API, Worker)

- Status: Proposed
- Date: 2026-12-08

## Context
One engineer, one database, strong need for transactional consistency between documents, jobs and the outbox. Document parsing (Tika/PDFBox) is CPU/memory spiky and must not affect chat latency.

## Decision
Single Maven multi-module repository: `documind-common`, `documind-core` (domain modules: auth, tenant, user, document, ingestion, rag, agent, evaluation, billing, audit), and two Spring Boot applications `documind-api` and `documind-worker`, plus `documind-eval` (CLI). Each module uses `domain / application / infrastructure` packages; boundaries are verified by tests. Spring MVC + virtual threads rather than WebFlux.

## Alternatives considered
- Single application with a profile switch: simpler build, but the worker would carry web dependencies and the API would carry Tika (~60 MB of parsers).
- Microservices: unjustified operational cost and distributed transactions.
- WebFlux: reactive complexity without benefit; virtual threads cover blocking I/O.

## Consequences
+ Independent scaling (worker scale-to-zero), shared domain code, one schema.
− Shared database couples roles; schema migrations must stay backward compatible across one release (expand/contract).
