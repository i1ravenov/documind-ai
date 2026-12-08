# C4 Level 1 — System Context

```mermaid
C4Context
    title DocuMind AI — System Context

    Person(owner, "Tenant Owner / Admin", "Manages workspace, members, documents, usage")
    Person(member, "Member", "Uploads documents, asks questions, compares contracts")
    Person(reviewer, "Portfolio reviewer", "Explores public demo tenant")

    System(documind, "DocuMind AI", "Multi-tenant document intelligence: ingestion, RAG with citations, AI tools, usage tracking")

    System_Ext(bedrock, "Amazon Bedrock", "Claude (EU geo inference profiles), Titan Text Embeddings V2 (in-region)")
    System_Ext(email, "Email delivery (P2: Amazon SES)", "Invitation emails — logged only in v1")
    System_Ext(github, "GitHub / GitHub Actions", "Source, CI/CD, OIDC to AWS")

    Rel(owner, documind, "Uses", "HTTPS")
    Rel(member, documind, "Uses", "HTTPS")
    Rel(reviewer, documind, "Uses demo", "HTTPS")
    Rel(documind, bedrock, "Embeddings & chat completions", "AWS SDK / HTTPS")
    Rel(documind, email, "Sends invitations", "SES API (P2)")
    Rel(github, documind, "Builds & deploys", "ECR push, CDK deploy")
```

## Trust boundaries

1. **Internet ↔ DocuMind edge** (CloudFront/ALB): unauthenticated traffic, TLS termination, rate limits.
2. **DocuMind ↔ Bedrock**: data leaves our VPC to an AWS-managed service; EU-only inference profiles; prompts contain tenant document excerpts.
3. **Tenant ↔ tenant** (logical boundary inside DocuMind): enforced by membership checks, RLS, and per-tenant S3 prefixes.
4. **Document content ↔ instructions**: uploaded/retrieved text is untrusted data and never treated as instructions.
