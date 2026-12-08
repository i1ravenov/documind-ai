# ADR-0002: Version baseline — Java 25, Spring Boot 4.1.x, Spring AI 2.0.x

- Status: Proposed
- Date: 2026-12-08

## Context
CLAUDE.md requires Java 25 and Spring Boot 4.x with a stable Spring AI release. Verified 2026-12-08: Spring Boot 4.1.2 is the latest GA (2026-10-23); Spring AI 2.0.2 is the latest stable (2.1 is RC) and supports Boot 4.0.x/4.1.x; Boot 4.x supports Java 17–25.

## Decision
Java 25 (Temurin), Spring Boot 4.1.x (latest patch at bootstrap), Spring AI 2.0.x, Spring Cloud AWS 4.x, PostgreSQL 17 + pgvector 0.8.x, Testcontainers 2.x. Upgrade to Spring AI 2.1 / Boot 4.2 only after GA and evaluation.

## Alternatives considered
- Spring Boot 3.5 + Spring AI 1.1: mature, but violates the Boot 4.x requirement and would require a migration later.
- Spring AI 2.1 RC: newest features, not stable.

## Update 2026-12-08 (DM-001)
Pinned Spring Boot **4.1.3** and Spring AI **2.0.3** (Spring AI 2.0.3 itself builds on Boot 4.1.3); the full dependency set is verified by tests on Java 25. Spring Boot 4.2.0 and Spring AI 2.1.0 reached GA on 2026-11-19/20; upgrading is a separate, evaluated step (both move together, since Spring AI 2.1.0 builds on Boot 4.2.0).

## Consequences
+ Current, supported stack; Jackson 3; Framework 7 resilience features available.
− Fewer community examples for Spring AI 2.x; some third-party starters may lag (validated in DM-001).
