# ADR-0003: Bedrock models and EU data residency strategy

- Status: Proposed
- Date: 2026-12-08

## Context
Target region eu-north-1. Bedrock availability there (verified 2026-12-08): Titan Text Embeddings V2 in-region; Claude Haiku 5.5 / Sonnet 5.5 only via EU geo or Global cross-region inference profiles; Nova Lite in-region; no reranker in eu-north-1 (Amazon Rerank available in eu-central-1); Nova Multimodal Embeddings not available.

## Decision
- Embeddings: `amazon.titan-embed-text-v2:0`, 1024 dimensions, normalized, in-region.
- Chat default: `eu.anthropic.claude-haiku-5-5` (EU geo profile; routes only to EU regions).
- Tools/report/judge: Claude Sonnet 5.5 EU geo profile (ID verified before use).
- Fallback: Nova Lite in-region.
- Global inference profiles are forbidden (IAM deny) to keep inference in the EU.
- All model IDs and prices are configuration.

## Alternatives considered
- Deploy in eu-central-1 (Frankfurt) for broader in-region model availability: viable fallback if eu-north-1 quotas are insufficient; slightly different prices.
- Cohere Embed v4 (EU profile): higher quality possibly, but cross-region for every ingestion call; evaluate later.

## Consequences
+ EU data residency; cheap embeddings; strong chat models.
− Chat calls may be served from another EU region (latency +10–40 ms); IAM must allow foundation-model ARNs in all destination regions; changing embedding model requires full re-index.
