# ADR-0009: Local AWS emulation with moto server (not LocalStack)

- Status: Proposed
- Date: 2026-12-08

## Context
CLAUDE.md suggests LocalStack. Since release 2026.03.0, LocalStack ships as a single image that requires an auth token (free Hobby tier requires an account). CI would need a secret token.

## Decision
Use moto in server mode (Apache-2.0, `motoserver/moto` image) for S3, SQS and Secrets Manager in Docker Compose and Testcontainers (GenericContainer). Bedrock is replaced by deterministic fakes in tests; real Bedrock is used in tagged manual tests.

## Alternatives considered
- LocalStack with Hobby token: higher fidelity; requires account + token in CI.
- ElasticMQ (SQS) + S3Mock: two containers, both solid; no Secrets Manager.

## Consequences
+ No accounts/tokens; one container; free in CI.
− Some SQS behaviours (visibility/redrive timing) are approximations; DLQ behaviour additionally verified in the deployed dev environment.
