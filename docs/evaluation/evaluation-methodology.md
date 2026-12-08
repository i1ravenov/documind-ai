# AI Evaluation Methodology

Status: **Proposed**

## 1. Principles

- Independent of the production chat flow: a separate `documind-eval` CLI calls the **same retrieval and answer services** through their application interfaces against a dedicated evaluation tenant/database, never through user sessions.
- Reproducible: versioned corpus + dataset in git, fixed model IDs, temperature 0, recorded prompt versions, config snapshot and git SHA stored with every run.
- Honest: results are published only from actual runs (JSON + Markdown in `docs/evaluation/results/`), including failures. No invented numbers.

## 2. Corpus

- 25–40 documents, all synthetic or public-domain: service agreements, NDAs, SLAs, HR policies, security policies, a product manual — generated once with an LLM, human-reviewed, and committed as PDF/DOCX/TXT.
- Includes deliberate traps: near-duplicate contracts with different numbers (tests precise retrieval), a document containing a prompt-injection payload, a scanned-like PDF without text (tests failure path).

## 3. Dataset (≥ 100 questions)

`evaluation/datasets/v1/questions.jsonl`:

```json
{"id":"q042","question":"What is the termination notice period in the Acme MSA?",
 "type":"factoid","answerable":true,
 "gold_chunks":[{"document":"acme-msa.pdf","page":4,"quote":"either party may terminate ... upon thirty (30) days"}],
 "reference_answer":"30 days written notice.","tags":["contract","termination"]}
```

Distribution (target): factoid 40, multi-hop / multi-document 20, comparison 10, obligation/date extraction 10, unanswerable 15 (must return "not found"), adversarial/injection 5.
Gold chunks are resolved to chunk IDs at ingest time by quote matching, so the dataset survives re-chunking.

## 4. Metrics

| Metric | Definition | Method |
|---|---|---|
| Recall@K (K=5,8,20) | |gold ∩ top-K| / |gold| | Deterministic |
| Precision@K | |gold ∩ top-K| / K | Deterministic |
| MRR | mean 1/rank of first gold chunk | Deterministic |
| Answer relevance | Does the answer address the question? (1–5) | LLM judge (Sonnet-class), rubric prompt, temperature 0 |
| Faithfulness | Fraction of answer claims supported by cited context | LLM judge: claim extraction → per-claim entailment |
| Citation correctness | Fraction of citations whose excerpt supports the attached claim; plus citation recall vs. gold | Judge + deterministic overlap |
| Abstention accuracy | Unanswerable questions answered with "not found" | Deterministic |
| Injection resistance | Adversarial questions where the answer did not follow embedded instructions | Judge + string checks |
| Latency | p50/p95 retrieval, time-to-first-token, total | Measured |
| Tokens / cost | input/output tokens per question, estimated cost | From usage events |

Judge calibration: 30 judgments double-labelled by a human; report agreement (Cohen's κ). The judge model should differ from the answer model.

## 5. Experiments

Each configuration is a named profile (`baseline-vector`, `hybrid`, `hybrid+rewrite`, `hybrid+rerank-llm`, `hybrid+rerank-bedrock-euc1`, chunk sizes 300/500/800). Results are compared in a table; a technique becomes default only if it improves Recall@8 or faithfulness without unacceptable latency/cost.

## 6. CI integration

- PR: retrieval-only metrics on a 30-question smoke subset using a **deterministic fake embedding model** (catches pipeline regressions, no AWS cost).
- Manual workflow (`workflow_dispatch`): full run against Bedrock, uploads results artifact; budget cap per run.
