# Deploying CampusX to AWS (M10)

Target: one EC2 instance running Docker Compose (web app in Nginx, API, MySQL, Redis, Kafka), plus real S3 and DynamoDB,
an IAM role instead of access keys, logs in CloudWatch, and auto-deploy from `main`.

## Cost (December 2026, check the AWS Pricing Calculator before launching)

* New accounts (opened after July 2025): $100 credits at sign-up, up to $100 more for console activities,
  "Free plan" for 6 months or until credits run out. Accounts older than that may still have 750 h/month of
  t2/t3.micro free for 12 months.
* This setup in ap-south-1 (Mumbai), on-demand: t3.small ≈ $16/month (t3.micro ≈ $8), 20 GB gp3 ≈ $2,
  public IPv4 ≈ $3.60, DynamoDB/S3/CloudWatch at demo scale ≈ $0 (always-free limits). Total ≈ $14-22/month,
  covered by the credits. Stop the instance between demos to pay only for the disk and IP.
* `setup-aws.sh` creates a **$1 budget alert** so you hear about any surprise immediately.

Managed upgrade path: RDS for MySQL, ElastiCache for Redis, MSK for Kafka. They cost more, which is why the
demo runs everything on one box.

## 1. Prerequisites

* AWS account, AWS CLI v2 configured with an admin user (`aws configure` or `aws sso login`).
* An EC2 key pair in your region (EC2 console → Key pairs → Create, download the `.pem`).
* The GitHub repo with CI green (the `publish` job pushes `ghcr.io/<you>/campusx:latest` and
  `ghcr.io/<you>/campusx-web:latest` on every push to main).

## 2. Create the AWS resources (one time)

```bash
REGION=ap-south-1 \
BUCKET=campusx-images-$RANDOM \
MY_IP=$(curl -s https://checkip.amazonaws.com) \
ALERT_EMAIL=you@example.com \
./deploy/aws/setup-aws.sh
```

It creates the private S3 bucket (with CORS for pre-signed PUTs), the 3 on-demand DynamoDB tables, the IAM role
`campusx-ec2-role` with a least-privilege policy (`deploy/aws/iam-app-policy.json`), security group `campusx-sg`
(SSH from your IP only, 80/443 open) and the budget alert. Note the bucket name and security group id it prints.

**Why an IAM role and not access keys?** The instance gets short-lived credentials from the instance metadata
service, rotated automatically. Nothing secret sits in code, `.env` or the image, and the policy only allows the
exact tables, bucket prefix and log group the app needs. The policy also allows `s3:DeleteObject` (the image
worker deletes rejected photos) and `rekognition:DetectModerationLabels` (only used when `IMAGE_MODERATION=rekognition`).
If you ran the script before 2026-12-20, re-run the `aws iam put-role-policy` step from it to pick up those two.

## 3. Launch the instance

```bash
aws ec2 run-instances --region ap-south-1 \
  --image-id resolve:ssm:/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64 \
  --instance-type t3.small \
  --key-name <your-key-pair> \
  --security-group-ids <sg-id-from-step-2> \
  --iam-instance-profile Name=campusx-ec2-role \
  --block-device-mappings 'DeviceName=/dev/xvda,Ebs={VolumeSize=20,VolumeType=gp3}' \
  --metadata-options HttpTokens=required \
  --user-data file://deploy/aws/ec2-user-data.sh \
  --tag-specifications 'ResourceType=instance,Tags=[{Key=Name,Value=campusx}]'
```

User data installs Docker + Compose and adds a 2 GB swap file (the spec's memory caveat). Get the public IP:
`aws ec2 describe-instances --filters Name=tag:Name,Values=campusx --query 'Reservations[].Instances[].PublicIpAddress'`.

## 4. First start on the instance

```bash
scp -i key.pem docker-compose.prod.yml ec2-user@<ip>:~/campusx/
ssh -i key.pem ec2-user@<ip>
cd ~/campusx
cat > .env <<ENV
APP_IMAGE=ghcr.io/<your-github-user>/campusx:latest
WEB_IMAGE=ghcr.io/<your-github-user>/campusx-web:latest
JWT_SECRET=$(openssl rand -base64 48)
DB_PASSWORD=$(openssl rand -hex 16)
MYSQL_ROOT_PASSWORD=$(openssl rand -hex 16)
S3_BUCKET=<bucket-from-step-2>
AWS_REGION=ap-south-1
CAMPUS_EMAIL_DOMAIN=<your-campus-domain>
APP_URL=http://<ip-or-domain>          # used in email links
ADMIN_EMAILS=<your-campus-email>       # becomes a moderator on sign-up
MAIL_USERNAME=<SES SMTP username>      # step 4a
MAIL_PASSWORD=<SES SMTP password>
MAIL_FROM=CampusX <no-reply@<verified-domain-or-address>>
SERPAPI_KEY=                           # optional: live online prices
ENV
chmod 600 .env
echo <github-PAT-with-read:packages> | docker login ghcr.io -u <your-github-user> --password-stdin
docker compose -f docker-compose.prod.yml up -d
curl localhost/actuator/health
```

Open `http://<ip>/` for the web app and `http://<ip>/swagger-ui.html` for the API docs. Logs: CloudWatch → Log groups → `/campusx/prod`.

## 4a. Email with Amazon SES (verification, password reset, match emails)

1. SES console (ap-south-1) → Identities → verify your sending address or domain.
2. New SES accounts are in the *sandbox*: they can only send to verified addresses. Request production access
   (Account dashboard → Request production access) before real students sign up.
3. SMTP settings → Create SMTP credentials → put the username and password in `.env` as above.
   Cost: $0.10 per 1,000 emails; CampusX only emails links, 95%+ matches and reminders users asked for.

Without SES set up, sign-up still works but nobody receives the verification link; for a private demo you can set
`REQUIRE_EMAIL_VERIFICATION=false` in `.env`.

## 5. Auto-deploy from main

In the GitHub repo, Settings → Secrets and variables → Actions:

* Secrets: `EC2_HOST` (public IP), `EC2_USER` (`ec2-user`), `EC2_SSH_KEY` (contents of the `.pem`),
  `GHCR_TOKEN` (a PAT with `read:packages`).
* Variable: `DEPLOY_ENABLED` = `true`.

Every push to `main` then runs tests → builds and pushes the image → SSHes in and runs
`docker compose pull && docker compose up -d`. SSH is limited to your IP by the security group, so for CI
deploys either add GitHub's runner IP ranges or temporarily open port 22; a safer upgrade is AWS SSM Run Command.

## 4b. Optional: photo checks, push and tracing

* **Rekognition photo check:** add `IMAGE_MODERATION=rekognition` to `.env`. About $1 per 1,000 images
  (new-account credits cover a campus pilot easily). Without it, only tiny or blank photos are rejected.
* **Push notifications** need HTTPS (step 6). Keys are generated on first start; set `VAPID_SUBJECT=mailto:you@yourdomain`.
* **Tracing:** off by default in production. To use it, run Jaeger (or the AWS Distro for OpenTelemetry collector
  for X-Ray), then set `TRACING_EXPORT_ENABLED=true` and `OTLP_TRACES_ENDPOINT`. Keep `TRACING_SAMPLING=0.1`.

## 6. HTTPS (optional, needs a domain)

Point a domain's A record at the IP, then run certbot with the nginx plugin, or put the instance behind an
Application Load Balancer with an ACM certificate (not free).

## Tear down

Terminate the instance, then delete the DynamoDB tables, empty and delete the bucket, and delete the role and
security group, so nothing keeps billing.
