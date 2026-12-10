# ADR-0006: Self-issued JWT authentication (Spring Security), not Amazon Cognito

- Status: Accepted (implemented in DM-005)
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

## Implementation notes (2026-12-10, DM-005)
- **Keys:** PEM EC P-256 key pair from `DOCUMIND_JWT_SIGNING_KEY` / `DOCUMIND_JWT_PUBLIC_KEY` (Secrets Manager in AWS);
  `kid` = RFC 7638 thumbprint. Rotation: deploy the new pair and put the old public key in
  `DOCUMIND_JWT_PREVIOUS_PUBLIC_KEYS` for at least one access-token lifetime. Without a key the API refuses to start,
  unless `documind.auth.jwt.allow-ephemeral-key=true` (local profile and tests only).
- **Validation:** ES256 only, known `kid`, `iss`, `aud`, `exp`/`nbf` with 30 s skew, `sub` must be a UUID.
- **Passwords:** bcrypt cost 12 behind `DelegatingPasswordEncoder` (`{bcrypt}` prefix allows a later Argon2id move).
  bcrypt only uses 72 bytes, so the policy caps passwords at 72 UTF-8 bytes instead of 128 characters.
- **Lockout:** every 5th consecutive failure locks the account for 15 min, doubling each time, capped at 24 h.
  Locked, unknown and wrong-password logins return the same 401, with a dummy bcrypt check for equal timing.
- **Refresh:** cookie `documind_refresh`; single-use rotation under a row lock; reuse revokes the family.
  Known trade-off: two tabs refreshing with the same token at once look like reuse and sign the user out.
- **Module boundary:** JWT and password code live in `ai.documind.auth` (core). The worker excludes that package
  from component scanning, so it never needs the signing key.
