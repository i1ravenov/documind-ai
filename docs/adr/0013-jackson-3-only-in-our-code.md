# ADR-0013: Jackson 3 only in our code; Jackson 2 tolerated as a transitive dependency

- Status: Accepted
- Date: 2026-12-08

## Context
Spring Boot 4 / Spring Framework 7 use Jackson 3 (`tools.jackson.*`) by default, as do Spring AI 2.0 and
Spring Cloud AWS 4. The AWS SDK uses its own shaded Jackson. The only source of Jackson 2 in the build is
springdoc-openapi 3.x → `swagger-core-jakarta` (API module only). As of 2026-12-08 no swagger-core release
supports Jackson 3 (latest 2.2.56 depends on Jackson 2.22), so every springdoc version needs Jackson 2.

Jackson 2 and 3 can coexist safely: different Maven groupIds (`com.fasterxml.jackson.core` vs
`tools.jackson.core`) and different Java packages (`com.fasterxml.jackson.databind` vs
`tools.jackson.databind`). Both share `com.fasterxml.jackson.annotation` (Jackson 3 depends on
`jackson-annotations` 2.x by design).

## Decision
- All DocuMind code (main and test) uses Jackson 3 only. Jackson 2 annotations are allowed.
- Jackson 2 is tolerated **only as a transitive dependency** (currently springdoc → swagger-core).
- Guardrails:
  1. Maven Enforcer `bannedDependencies` with `searchTransitive=false` rejects any *direct* Jackson 2
     dependency (`jackson-core`, `jackson-databind`, `dataformat/datatype/module` groups,
     `spring-boot-jackson2`).
  2. ArchUnit rule `JacksonArchitectureRules.NO_JACKSON_2` (run in core, api, worker) forbids classes in
     `ai.documind..` from depending on Jackson 2 packages. A negative test proves the rule detects violations.
- Re-evaluate when swagger-core/springdoc support Jackson 3: Jackson 2 should then disappear without code changes.

## Alternatives considered
- **Strict Jackson 3 only** (remove springdoc, serve `docs/api/openapi.yaml` statically, add a custom
  contract test): no Jackson 2 at all, but loses the generated spec and Swagger UI and adds maintenance,
  for little practical benefit.
- **No guardrails**: risk that code accidentally imports `com.fasterxml.jackson.databind.ObjectMapper` and
  serializes with a differently configured mapper.

## Consequences
+ Generated OpenAPI spec and Swagger UI stay available; our code has a single Jackson configuration.
− ~2 MB of Jackson 2 in the API jar and a second Jackson line to watch for CVEs (Dependabot covers it).
− If Jackson 2 ever arrives transitively in the worker, enforcer will not flag it (by design); the ArchUnit rule still guards usage.
