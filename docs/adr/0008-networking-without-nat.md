# ADR-0008: Networking without NAT gateway or interface endpoints

- Status: Proposed
- Date: 2026-12-08

## Context
eu-north-1 prices (2026-12-08): NAT gateway $0.046/h (~$34/month) + $0.046/GB; interface endpoint $0.0105/h per AZ (~$7.7/month each; ≥6 needed ≈ $46). Public IPv4 $0.005/h (~$3.65/month).

## Decision
Fargate tasks in public subnets with public IPs; security groups: API accepts traffic only from the ALB SG; worker has no ingress. RDS in isolated subnets reachable only from task SGs. S3 via free gateway endpoint. ALB restricted to the CloudFront origin-facing prefix list plus a secret header.

## Alternatives considered
- Private subnets + NAT: standard pattern, +$34/month.
- Private subnets + interface endpoints: +$46/month, more secure egress control.
- fck-nat/NAT instance on t4g.nano: cheap (~$3–4) but self-managed, single point of failure.

## Consequences
+ Saves ~$30–45/month (~40% of the demo budget).
− Tasks have public IPs (no inbound allowed); egress not restricted by network controls. Revisit for production customers.
