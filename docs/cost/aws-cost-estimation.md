# AWS Monthly Cost Estimate

Status: **Estimate, not a quote.** Pricing retrieved **2026-12-08** from the AWS Price List API
(`aws pricing get-products`, location "EU (Stockholm)"), on-demand, USD, excluding tax.
Re-verify before deployment (backlog DM-040). 1 month = 730 hours.

## 1. Unit prices used (eu-north-1)

| Item | Unit price | Source usagetype |
|---|---|---|
| Fargate ARM vCPU | $0.0356 / vCPU-h | `EUN1-Fargate-ARM-vCPU-Hours:perCPU` |
| Fargate ARM memory | $0.00392 / GB-h | `EUN1-Fargate-ARM-GB-Hours` |
| Fargate x86 vCPU / GB (reference) | $0.0445 / $0.0049 | `EUN1-Fargate-vCPU-Hours:perCPU` |
| RDS db.t4g.micro PostgreSQL Single-AZ | $0.016 / h | `EUN1-InstanceUsage:db.t4g.micro` |
| RDS db.t4g.small PostgreSQL Single-AZ | $0.033 / h | `EUN1-InstanceUsage:db.t4g.small` |
| RDS gp3 storage | $0.12 / GB-month | `EUN1-RDS:GP3-Storage` |
| ALB hour | $0.02394 / h | `EUN1-LoadBalancerUsage` |
| ALB LCU | $0.0076 / LCU-h | `EUN1-LCUUsage` |
| Public IPv4 (in use) | $0.005 / h | `EUN1-PublicIPv4:InUseAddress` |
| Secrets Manager | $0.40 / secret-month | `EUN1-AWSSecretsManager-Secrets` |
| CloudWatch Logs ingest / storage | $0.54 / GB, $0.028 / GB-month | `EUN1-DataProcessing-Bytes` |
| S3 Standard | ~$0.023 / GB-month (first tier) | `EUN1-TimedStorage-ByteHrs` |
| Interface VPC endpoint (avoided) | $0.0105 / h per AZ | `EUN1-VpcEndpoint-Hours` |
| NAT gateway (avoided) | $0.046 / h + $0.046 / GB | `EUN1-NatGateway-Hours` |
| **Titan Text Embeddings V2** | **$0.000021 / 1K input tokens** | `EUN1-TitanEmbeddingV2-Text-input-tokens` |
| Claude Haiku 4.5 (in-region, mantle) | $0.0011 / 1K in, $0.0055 / 1K out | `EUN1-anthropic.claude-haiku-4-5-mantle-*` |
| Nova Lite input | $0.000065 / 1K tokens | `EUN1-NovaLite-input-tokens` |
| **Claude Haiku 5.5 / Sonnet 5.5 (EU geo)** | **Not found in the Price List API on 2026-12-08** | Check https://aws.amazon.com/bedrock/pricing/ |

**Planning assumption** (until verified): Haiku-class = $1.10 / $5.50 per 1M in/out tokens (Haiku 4.5 regional
price as proxy); Sonnet-class = $3.30 / $16.50 per 1M (assumed 3× Haiku). These assumptions are
seeded into `model_pricing` with `source_url` and `retrieved_at` and must be replaced with verified values.

## 2. Always-on demo environment

| Component | Sizing | Calculation | Monthly |
|---|---|---|---|
| API on Fargate (ARM) | 0.5 vCPU / 1 GB, 24×7 | (0.5×0.0356 + 1×0.00392)×730 | **$15.86** |
| Worker on Fargate (ARM) | 1 vCPU / 2 GB, ~60 h/month (scale-to-zero) | 0.04344×60 | **$2.61** |
| RDS PostgreSQL | db.t4g.micro + 20 GB gp3 | 0.016×730 + 20×0.12 | **$14.08** |
| RDS backups | 7 days, ≤ allocated storage | free up to 100% of storage | $0.00 |
| ALB | 1 ALB, ~0.2 LCU avg | 0.02394×730 + 0.2×0.0076×730 | **$18.59** |
| Public IPv4 | ALB ×2 AZ + API task (+ worker ~60 h) | (2+1)×0.005×730 + 0.3 | **$11.25** |
| Secrets Manager | 3 secrets | 3×0.40 | **$1.20** |
| CloudWatch | ~2 GB logs, 10 alarms, ≤10 custom metrics, 1 dashboard | 1.08 + 1.00 + 3.00 + 0–3 | **$5–8** |
| ECR | ~1.5 GB images (lifecycle 10) | 1.5×0.10 | $0.15 |
| S3 | < 2 GB docs + web assets, low requests | | $0.10 |
| SQS | < 1M requests (free tier) | | $0.00 |
| CloudFront | Always-free tier (1 TB, 10M requests) | | $0.00 |
| Route 53 (optional custom domain) | 1 hosted zone | | $0.50 |
| Data transfer out | < 100 GB (free tier aggregate) | | $0.00 |
| **Infrastructure subtotal** | | | **≈ $70–73** |
| Bedrock — chat (Haiku-class) | 1,500 questions × 3,000 in / 300 out tokens | 4.5M×1.10 + 0.45M×5.50 per 1M | $7.43 |
| Bedrock — tools (Sonnet-class) | 100 calls × 15k in / 1.5k out | 1.5M×3.30 + 0.15M×16.50 | $7.43 |
| Bedrock — embeddings (Titan V2) | 200 docs × 30k tokens + queries | 6.5M × $0.021 per 1M | $0.14 |
| Bedrock — evaluation runs | 2 full runs × 100 questions (answer + judge) | ~$2.5/run | $5.00 |
| **Bedrock subtotal** | | | **≈ $15–20** (hard-capped by tenant budgets) |
| **Total always-on demo** | | | **≈ $85–95 / month** |

Within the $60–100 target, but close to the upper bound. The ALB + its two IPv4 addresses (~$26) are the
largest fixed item.

## 3. Development environment

Most development runs locally (Docker Compose + real Bedrock calls, ~$2–5/month of tokens).
The AWS `dev` environment is deployed only in week 5 and torn down (or scaled to zero + RDS stopped) when idle:

| Scenario | Estimate |
|---|---|
| Local-only weeks 1–4 (Bedrock tokens only) | $2–5 / month |
| `dev` stack deployed 8 h/day, 22 days, RDS stopped otherwise | ~$25–35 / month |
| Snapshot-and-destroy between sessions | ~$5–10 / month |

Note: a stopped RDS instance restarts automatically after 7 days; storage is still billed.

## 4. Cost levers (if we must go lower)

| Lever | Savings | Trade-off |
|---|---|---|
| Schedule API to 0 tasks and stop RDS 00:00–08:00 | ~$10–15 | Demo unavailable at night |
| Fargate Spot for worker | ~$1–2 | Interruptions (job lease handles it) |
| Compute Savings Plan (1 yr, no upfront) | ~20% of Fargate | Commitment |
| Replace ALB with API Gateway HTTP API + VPC Link + Cloud Map | ~$25 | 30 s integration timeout breaks SSE streaming → rejected for v1 |
| Smaller embeddings (512 dims) | storage only | Lower recall — measure first |
| Tighter tenant AI budgets on public demo | variable | Less generous demo |

## 5. Cost risks and guards

| Risk | Guard |
|---|---|
| Abuse of public demo drives Bedrock spend | Per-tenant monthly budget (default $1 for self-sign-up tenants), per-user rate limits, max input lengths, global kill switch (`DOCUMIND_AI_ENABLED=false`) |
| Runaway worker (poison message loops) | DLQ after 5 receives; scale-to-zero; alarms |
| Log explosion | 14-day retention, INFO default, no payload logging |
| Accidental expensive resources | cdk-nag, PR review of `cdk diff`, Budgets at 50/80/100%, Cost Anomaly Detection |
| Forgotten dev stack | Budget alert + `make dev-down` documented; tag `env=dev` |
| Price changes | Prices are data (`model_pricing` with effective dates); this document records retrieval date |
