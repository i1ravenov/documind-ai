# AWS Infrastructure Design

Status: **Proposed — nothing deployed.** Region: **eu-north-1 (Stockholm)**. IaC: AWS CDK v2 (Java).

## 1. Topology

```mermaid
flowchart TB
    subgraph Internet
      U[Users]
      GH[GitHub Actions<br/>OIDC]
    end
    CF[CloudFront distribution<br/>default cert, OAC to web bucket<br/>/api/* → ALB origin]
    U --> CF
    subgraph VPC["VPC 10.20.0.0/16 — 2 AZs, NO NAT gateway"]
      subgraph Public["Public subnets (a, b)"]
        ALB[ALB<br/>HTTPS listener (ACM) — SG: CloudFront prefix list only]
        API[ECS Fargate: API<br/>ARM64 0.5 vCPU / 1 GB<br/>public IP, SG: ingress from ALB only]
        WK[ECS Fargate: Worker<br/>ARM64 1 vCPU / 2 GB<br/>desired 0..1, no ingress]
      end
      subgraph Isolated["Isolated subnets (a, b) — no internet route"]
        RDS[(RDS PostgreSQL 17<br/>db.t4g.micro, Single-AZ, 20 GB gp3<br/>encrypted, SG: 5432 from API/Worker SGs)]
      end
      S3GW[S3 Gateway endpoint (free)]
    end
    CF --> ALB --> API
    API --> RDS
    WK --> RDS
    API & WK --> S3GW --> S3D[(S3 documents bucket)]
    CF --> S3W[(S3 web bucket)]
    API -->|internet egress via public IP, TLS| SQS[[SQS + DLQ]]
    SQS --> WK
    API & WK -->|TLS| BR[Bedrock runtime eu-north-1<br/>EU geo inference profiles]
    API & WK --> SM[Secrets Manager]
    API & WK --> CWL[CloudWatch Logs/Metrics]
    GH -->|assume role| ECR[ECR repos] & CFN[CloudFormation]
    SQS -. depth alarm .-> AS[App Auto Scaling<br/>worker 0↔1]
```

### Why no NAT gateway
A NAT gateway in eu-north-1 costs $0.046/h (~$33.6/month) + $0.046/GB. Interface VPC endpoints cost
$0.0105/h each per AZ (~$7.7/month); we would need ≥6 (ECR api, ECR dkr, Logs, Secrets Manager, SQS,
Bedrock runtime) ≈ $46/month in one AZ. Instead, Fargate tasks run in **public subnets with a public IPv4**
($0.005/h ≈ $3.65/month each) and security groups that allow **no inbound traffic** except ALB → API.
All egress is TLS to AWS public endpoints. RDS stays in isolated subnets. See ADR-0008.

## 2. Resources

| Area | Resource | Configuration | Notes |
|---|---|---|---|
| Network | VPC | 2 AZs, public + isolated subnets, S3 gateway endpoint | ALB requires 2 AZs |
| Edge | CloudFront | Web bucket via OAC; `/api/*` → ALB (custom header secret validated by ALB rule); caching disabled for API; HTTP/2; TLS 1.2+ | Free tier covers demo traffic |
| Edge | ALB | HTTPS 443 (ACM cert); SG ingress only from `com.amazonaws.global.cloudfront.origin-facing` prefix list; idle timeout 300 s (SSE) | Justified: TLS, health checks, stable target for CloudFront, SSE support |
| Compute | ECS cluster | Fargate, Container Insights **off** (cost) | |
| Compute | API service | 1 task, ARM64, 0.5 vCPU / 1 GB, rolling deploy (min 100% / max 200%), health `/actuator/health/readiness` | Circuit breaker deployment rollback |
| Compute | Worker service | 0–1 tasks, ARM64, 1 vCPU / 2 GB, Fargate (Spot optional), `stopTimeout` 120 s | Step scaling on SQS depth |
| Data | RDS PostgreSQL 17 | db.t4g.micro, Single-AZ, gp3 20 GB (autoscale to 50), storage encrypted (AWS key), backups 7 days, deletion protection on, Performance Insights free tier, `rds.force_ssl=1` | pgvector via `CREATE EXTENSION vector` |
| Data | S3 documents | Block Public Access, SSE-S3 (or SSE-KMS AWS-managed), bucket-owner-enforced, TLS-only policy, lifecycle: abort MPU 1 day, noncurrent expire 7 days | Prefix per tenant |
| Data | S3 web | Private, OAC only | |
| Messaging | SQS `documind-ingestion` | Standard, SSE-SQS, visibility 15 min, long polling 20 s, retention 4 days, redrive → DLQ maxReceiveCount 5 | |
| Messaging | SQS DLQ | retention 14 days, alarm on `ApproximateNumberOfMessagesVisible > 0` | |
| Registry | ECR | `documind-api`, `documind-worker`; scan on push; lifecycle keep last 10 | |
| Secrets | Secrets Manager | `db/app`, `db/system`, `jwt/signing-key` (rotation documented, manual v1) | Injected as ECS secrets |
| IAM | Task roles | Least privilege per role (below) | |
| IAM | GitHub OIDC role | ECR push + `cdk deploy` via CDK bootstrap roles; restricted to repo + `main` branch + environment | No long-lived keys |
| Observability | CloudWatch | Log groups 14-day retention; ~10 alarms; one dashboard | Avoid high-cardinality custom metrics |
| Cost | AWS Budgets | Monthly budget $100 with alerts at 50/80/100% (actual) and 100% (forecast); Cost Anomaly Detection | First 2 budgets free |

## 3. IAM (least privilege)

**API task role**
- `s3:PutObject`, `s3:GetObject` on `arn:aws:s3:::documind-docs-*/tenants/*`
- `sqs:SendMessage`, `sqs:GetQueueAttributes` on ingestion queue
- `bedrock:InvokeModel`, `bedrock:InvokeModelWithResponseStream` on: Titan V2 foundation model ARN in eu-north-1, the EU inference profile ARNs (Haiku 5.5, Sonnet 5.5) **and** the underlying foundation-model ARNs in each destination EU region (required for geo profiles), Nova Lite in eu-north-1
- `secretsmanager:GetSecretValue` only via execution role (ECS secrets), not task role

**Worker task role**
- `s3:GetObject`, `s3:DeleteObject`, `s3:ListBucket` (prefix-conditioned) on documents bucket
- `sqs:ReceiveMessage`, `sqs:DeleteMessage`, `sqs:ChangeMessageVisibility`, `sqs:GetQueueAttributes` on ingestion queue
- `bedrock:InvokeModel` on Titan V2 only

**Execution roles**: ECR pull, CloudWatch Logs, specific secrets.

SCP-style guardrail (documented, optional): deny `bedrock:*` on `global.*` inference profiles to keep data in the EU.

## 4. CDK stacks (Java, `infra/`)

| Stack | Contents | Deploy frequency |
|---|---|---|
| `DocuMind-Network` | VPC, subnets, SGs, S3 gateway endpoint | rare |
| `DocuMind-Data` | RDS, secrets, documents bucket, SQS+DLQ | rare (termination protection) |
| `DocuMind-App` | ECR (or separate), ECS cluster, API & worker services, ALB, autoscaling | every release |
| `DocuMind-Edge` | Web bucket, CloudFront, (optional) Route 53 + ACM in us-east-1 for custom domain | rare |
| `DocuMind-Ops` | Alarms, dashboard, budgets, anomaly monitor, SNS email topic | rare |
| `DocuMind-CI` | GitHub OIDC provider + deploy role | once |

Environments: `dev` (deployed on demand, torn down when idle) and `demo` (always on). Context-driven config, no hardcoded account IDs.
`cdk-nag` (AwsSolutions pack) runs in CI on `cdk synth`; suppressions justified inline.

## 5. Migrations in AWS

Flyway runs as a one-off ECS task (`documind-api` image with `--spring.profiles.active=migrate`) using the
`db/owner` credentials **before** the service update in the pipeline. The API runtime uses `documind_app`, which cannot alter schema.

## 6. Expensive resources to avoid (and why)

| Resource | Approx. monthly cost (eu-north-1) | Decision |
|---|---|---|
| NAT gateway | ~$34 + data | Avoid (public-IP tasks) |
| Interface VPC endpoints (×6) | ~$46/AZ | Avoid |
| RDS Multi-AZ | ~2× instance + storage | Avoid |
| OpenSearch Serverless | min. several OCUs → hundreds of $/month | Avoid (pgvector + FTS) |
| EKS | $73 control plane | Avoid |
| Bedrock Provisioned Throughput / reserved tokens | hundreds+/month | Avoid (on-demand only) |
| Container Insights, detailed monitoring, high-cardinality metrics | grows with tasks/metrics | Off; selective metrics |
| Bedrock Guardrails | per text unit | Optional P2 experiment, behind flag |

## 7. Pre-deployment checklist (approval gate)

1. Cost estimate re-verified with live pricing.
2. Budgets + anomaly detection deployed **first** (`DocuMind-Ops`).
3. Bedrock model access enabled for Titan V2, Claude Haiku 5.5, Sonnet 5.5 in the account (EU geo profile) and `GetInferenceProfile` confirms IDs/destinations.
4. Service quotas checked (Bedrock TPM/RPM for eu-north-1; Fargate vCPU).
5. `cdk diff` reviewed and explicit user approval recorded.
