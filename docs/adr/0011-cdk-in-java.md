# ADR-0011: AWS CDK in Java

- Status: Proposed
- Date: 2026-12-08

## Decision
CDK v2 app in Java under `infra/` (separate Maven build), with cdk-nag and template assertions tests.

## Alternatives considered
- TypeScript CDK: largest community; second language in the repo.
- Terraform: not required; CDK requested.

## Consequences
+ Single language; reviewers see Java IaC. − Slower `cdk synth` (JVM), fewer examples than TypeScript.
