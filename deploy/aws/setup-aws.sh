#!/usr/bin/env bash
# One-time AWS setup for CampusX. Run from your laptop with the AWS CLI v2 logged in
# (aws configure / aws sso login) as an admin of YOUR account. Re-running is safe: existing
# resources are skipped. It creates: S3 bucket, 3 DynamoDB tables, IAM role + instance profile,
# security group, and a $1 budget alert. It does NOT launch the instance (see docs/DEPLOY_AWS.md).
#
# Usage: REGION=ap-south-1 BUCKET=campusx-images-<something-unique> MY_IP=$(curl -s https://checkip.amazonaws.com) \
#        ALERT_EMAIL=you@example.com ./deploy/aws/setup-aws.sh
set -euo pipefail

REGION=${REGION:-ap-south-1}
BUCKET=${BUCKET:?set BUCKET to a globally unique bucket name}
MY_IP=${MY_IP:?set MY_IP to your public IP, used for SSH access}
ALERT_EMAIL=${ALERT_EMAIL:?set ALERT_EMAIL for the budget alert}
ROLE=campusx-ec2-role
HERE=$(cd "$(dirname "$0")" && pwd)
ACCOUNT=$(aws sts get-caller-identity --query Account --output text)
echo "Account $ACCOUNT, region $REGION"

echo "== S3 bucket (private, CORS for pre-signed PUT)"
if ! aws s3api head-bucket --bucket "$BUCKET" 2>/dev/null; then
  aws s3api create-bucket --bucket "$BUCKET" --region "$REGION" \
    --create-bucket-configuration LocationConstraint="$REGION"
fi
aws s3api put-public-access-block --bucket "$BUCKET" --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
aws s3api put-bucket-cors --bucket "$BUCKET" --cors-configuration \
  '{"CORSRules":[{"AllowedMethods":["PUT","GET"],"AllowedOrigins":["*"],"AllowedHeaders":["*"],"MaxAgeSeconds":3000}]}'

echo "== DynamoDB tables (on-demand)"
create_table() {
  local table=$1 pk=$2 sk=$3
  if aws dynamodb describe-table --table-name "$table" --region "$REGION" >/dev/null 2>&1; then
    echo "  $table exists"; return
  fi
  aws dynamodb create-table --region "$REGION" --table-name "$table" --billing-mode PAY_PER_REQUEST \
    --attribute-definitions AttributeName="$pk",AttributeType=S AttributeName="$sk",AttributeType=S \
    --key-schema AttributeName="$pk",KeyType=HASH AttributeName="$sk",KeyType=RANGE >/dev/null
  echo "  created $table"
}
create_table campusx_messages conversationId sentAt
create_table campusx_conversations userId conversationId
create_table campusx_notifications userId createdAt

echo "== IAM role for the EC2 instance (no access keys anywhere)"
if ! aws iam get-role --role-name "$ROLE" >/dev/null 2>&1; then
  aws iam create-role --role-name "$ROLE" --assume-role-policy-document "file://$HERE/iam-trust-policy.json" >/dev/null
fi
sed "s/BUCKET_NAME/$BUCKET/" "$HERE/iam-app-policy.json" > /tmp/campusx-policy.json
aws iam put-role-policy --role-name "$ROLE" --policy-name campusx-app --policy-document file:///tmp/campusx-policy.json
if ! aws iam get-instance-profile --instance-profile-name "$ROLE" >/dev/null 2>&1; then
  aws iam create-instance-profile --instance-profile-name "$ROLE" >/dev/null
  aws iam add-role-to-instance-profile --instance-profile-name "$ROLE" --role-name "$ROLE"
fi

echo "== Security group: 22 from your IP only, 80/443 from anywhere"
VPC=$(aws ec2 describe-vpcs --region "$REGION" --filters Name=is-default,Values=true --query 'Vpcs[0].VpcId' --output text)
SG=$(aws ec2 describe-security-groups --region "$REGION" --filters Name=group-name,Values=campusx-sg Name=vpc-id,Values="$VPC" \
  --query 'SecurityGroups[0].GroupId' --output text)
if [ "$SG" = "None" ]; then
  SG=$(aws ec2 create-security-group --region "$REGION" --group-name campusx-sg --description "CampusX" --vpc-id "$VPC" \
    --query GroupId --output text)
  aws ec2 authorize-security-group-ingress --region "$REGION" --group-id "$SG" --protocol tcp --port 22 --cidr "$MY_IP/32"
  aws ec2 authorize-security-group-ingress --region "$REGION" --group-id "$SG" --protocol tcp --port 80 --cidr 0.0.0.0/0
  aws ec2 authorize-security-group-ingress --region "$REGION" --group-id "$SG" --protocol tcp --port 443 --cidr 0.0.0.0/0
fi
echo "  security group $SG"

echo "== Budget alert at \$1 (email when actual spend passes \$1)"
if ! aws budgets describe-budget --account-id "$ACCOUNT" --budget-name campusx-1usd >/dev/null 2>&1; then
  aws budgets create-budget --account-id "$ACCOUNT" \
    --budget '{"BudgetName":"campusx-1usd","BudgetLimit":{"Amount":"1","Unit":"USD"},"TimeUnit":"MONTHLY","BudgetType":"COST"}' \
    --notifications-with-subscribers "[{\"Notification\":{\"NotificationType\":\"ACTUAL\",\"ComparisonOperator\":\"GREATER_THAN\",\"Threshold\":100,\"ThresholdType\":\"PERCENTAGE\"},\"Subscribers\":[{\"SubscriptionType\":\"EMAIL\",\"Address\":\"$ALERT_EMAIL\"}]}]"
fi

echo
echo "Done. Next: launch the instance (docs/DEPLOY_AWS.md step 3) with:"
echo "  security group: $SG   instance profile: $ROLE   bucket: $BUCKET"
