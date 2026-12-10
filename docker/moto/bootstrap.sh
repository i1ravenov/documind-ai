#!/usr/bin/env bash
# Creates the local AWS resources in moto, mirroring the planned AWS setup
# (docs/architecture/aws-infrastructure.md). Idempotent: safe to run repeatedly.
set -euo pipefail

BUCKET="${DOCUMIND_DOCUMENTS_BUCKET:?}"
QUEUE="${DOCUMIND_INGESTION_QUEUE:?}"
DLQ="${QUEUE}-dlq"
REGION="${AWS_DEFAULT_REGION:?}"

echo "[bootstrap] endpoint=${AWS_ENDPOINT_URL} region=${REGION}"

# --- S3: private, encrypted documents bucket ---------------------------------------------------
if aws s3api head-bucket --bucket "${BUCKET}" 2>/dev/null; then
  echo "[bootstrap] bucket ${BUCKET} exists"
else
  aws s3api create-bucket --bucket "${BUCKET}" \
    --create-bucket-configuration "LocationConstraint=${REGION}" >/dev/null
  echo "[bootstrap] bucket ${BUCKET} created"
fi
aws s3api put-public-access-block --bucket "${BUCKET}" --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
aws s3api put-bucket-encryption --bucket "${BUCKET}" --server-side-encryption-configuration \
  '{"Rules":[{"ApplyServerSideEncryptionByDefault":{"SSEAlgorithm":"AES256"}}]}'

# --- SQS: ingestion queue with dead-letter queue (maxReceiveCount 5) --------------------------
DLQ_URL=$(aws sqs create-queue --queue-name "${DLQ}" \
  --attributes MessageRetentionPeriod=1209600 --query QueueUrl --output text)
DLQ_ARN=$(aws sqs get-queue-attributes --queue-url "${DLQ_URL}" \
  --attribute-names QueueArn --query Attributes.QueueArn --output text)

ATTRS_FILE="$(mktemp)"
cat > "${ATTRS_FILE}" <<JSON
{
  "VisibilityTimeout": "900",
  "ReceiveMessageWaitTimeSeconds": "20",
  "MessageRetentionPeriod": "345600",
  "RedrivePolicy": "{\"deadLetterTargetArn\":\"${DLQ_ARN}\",\"maxReceiveCount\":\"5\"}"
}
JSON
QUEUE_URL=$(aws sqs create-queue --queue-name "${QUEUE}" \
  --attributes "file://${ATTRS_FILE}" --query QueueUrl --output text)
# create-queue does not update an existing queue's attributes, so set them explicitly.
aws sqs set-queue-attributes --queue-url "${QUEUE_URL}" --attributes "file://${ATTRS_FILE}"
echo "[bootstrap] queue ${QUEUE} -> DLQ ${DLQ} (maxReceiveCount=5)"

# --- Secrets Manager: reachable (secrets arrive with later tasks, e.g. JWT signing key in DM-005)
aws secretsmanager list-secrets --max-results 1 >/dev/null
echo "[bootstrap] secretsmanager reachable"

echo "[bootstrap] done"
