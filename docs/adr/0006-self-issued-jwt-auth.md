# ADR-0006: Self-issued JWT authentication (Spring Security), not Amazon Cognito

- Status: Proposed
- Date: 2026-12-08

## Context
Need registration, login and tenant-aware authorization. The project aims to demonstrate backend security skills while staying cheap and portable.

## Decision
Spring Security OAuth2 Resource Server validating ES256 JWTs issued by the API itself (15-minute access tokens, `sub` = user ID). Opaque refresh tokens (hashed, rotated, reuse detection) in an HttpOnly Secure SameSite=Strict cookie. Passwords hashed with bcrypt (cost 12) via `DelegatingPasswordEncoder` (Argon2id optional). Signing key in Secrets Manager with `kid` for rotation.

## Alternatives considered
- Amazon Cognito: managed MFA/SSO, free tier generous; but adds AWS coupling, harder local dev, less to demonstrate. Could be swapped later since the API only needs JWT validation.
- Spring Authorization Server: full OAuth2 server — heavier than needed.

## Consequences
+ Portable, testable, no extra service.
− We own password storage, lockout, and key rotation; MFA/SSO are out of scope for v1.
