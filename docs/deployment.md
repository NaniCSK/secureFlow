# Deployment on AWS (EC2 + Docker Compose)

SecureFlow runs on one EC2 instance with the same `docker-compose.yml` as on a laptop, plus
`docker-compose.prod.yml` on top. GitHub Actions builds the images and pushes them to Amazon ECR;
the server pulls a version and starts it. Caddy serves HTTPS with a free Let's Encrypt certificate.

```text
 developer ── git tag v1.0.0 ──> GitHub Actions (release.yml)
                                    │  OIDC: assumes an IAM role, no stored AWS keys
                                    ▼
                               Amazon ECR  secureflow/<service>:v1.0.0
                                    │  pull (instance IAM role, via the ECR credential helper)
                                    ▼
 browser ──https──> EC2 (Ubuntu 24.04, Elastic IP, security group: 22 from you, 80/443 open)
                      Caddy :443 ─> nginx (frontend) ─┬─ /            Angular files
                                                      ├─ /api/**      api-gateway ─> services
                                                      └─ /oauth2/**   auth-service (Google login)
                      PostgreSQL, Kafka: no port open to the internet; nightly pg_dump to backups/
```

| File | Purpose |
|---|---|
| `docker-compose.prod.yml` | Images from ECR at `IMAGE_TAG`, Caddy, memory limits, no ports except 80/443 |
| `deploy/Caddyfile` | HTTPS for `DOMAIN`, HSTS, everything to the frontend's nginx |
| `deploy/production.env.example` | Template for the server's `.env` |
| `deploy/server-setup.sh` | One-time setup of a fresh instance (Docker, swap, updates, secrets, backup cron) |
| `deploy/deploy.sh` | Deploy or roll back: `deploy.sh v1.0.0` |
| `deploy/backup.sh` | `pg_dumpall` of every database, 7 days kept |
| `.github/workflows/release.yml` | Builds the six images and pushes them to ECR |

Measured memory with everything running: about 1.9 GB (each Java service 200–320 MB, Kafka about
380 MB, PostgreSQL about 140 MB). The limits in `docker-compose.prod.yml` add up to about 5 GB.

## 1. AWS account basics (once)

- MFA on the root user; a zero-spend budget with your email (Billing → Budgets).
- Region for everything below: **Asia Pacific (Mumbai) `ap-south-1`**. ECR, EC2 and Elastic IPs are
  regional; IAM and budgets are global.

## 2. ECR repositories

ECR (Elastic Container Registry) is a private Docker registry. Create six repositories
(ECR → Private registry → Repositories → Create):

`secureflow/api-gateway`, `secureflow/auth-service`, `secureflow/user-service`,
`secureflow/project-service`, `secureflow/notification-service`, `secureflow/frontend`

- **Tag immutability: Immutable.** A tag such as `v1.0.0` then always means the same image.
- **Lifecycle policy** (each repository → Lifecycle policy → Create rule): keep the last 5 images.
  Storage is billed per GB.

The registry address is `<account-id>.dkr.ecr.ap-south-1.amazonaws.com` (the `REGISTRY` setting).

## 3. Let GitHub push to ECR without keys (OIDC)

GitHub issues each workflow run a short-lived signed token saying "this is repository X, ref Y".
AWS checks the signature and lets that run assume an IAM role for about an hour. No access key
exists that could leak.

**Identity provider** (IAM → Identity providers → Add provider): OpenID Connect,
URL `https://token.actions.githubusercontent.com`, audience `sts.amazonaws.com`.

**Role** (IAM → Roles → Create role → Web identity → that provider, audience `sts.amazonaws.com`),
name `secureflow-github-release`. Replace the generated trust policy with this one. It allows only
version tags and manual runs on `main` of this repository:

```json
{
  "Version": "2012-10-17",
  "Statement": [{
    "Effect": "Allow",
    "Principal": { "Federated": "arn:aws:iam::<account-id>:oidc-provider/token.actions.githubusercontent.com" },
    "Action": "sts:AssumeRoleWithWebIdentity",
    "Condition": {
      "StringEquals": { "token.actions.githubusercontent.com:aud": "sts.amazonaws.com" },
      "StringLike": { "token.actions.githubusercontent.com:sub": [
        "repo:NaniCSK/secureFlow:ref:refs/tags/v*",
        "repo:NaniCSK/secureFlow:ref:refs/heads/main"
      ] }
    }
  }]
}
```

Permissions: an inline policy that can push only to the SecureFlow repositories:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": "ecr:GetAuthorizationToken", "Resource": "*" },
    { "Effect": "Allow",
      "Action": [ "ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:CompleteLayerUpload",
                  "ecr:InitiateLayerUpload", "ecr:PutImage", "ecr:UploadLayerPart" ],
      "Resource": "arn:aws:ecr:ap-south-1:<account-id>:repository/secureflow/*" }
  ]
}
```

In GitHub: Settings → Secrets and variables → Actions → **Variables**:
`AWS_REGION` = `ap-south-1`, `AWS_ROLE_ARN` = the role's ARN. They are not secrets: the role is
only usable from this repository's workflows.

## 4. The server

**Instance role** (IAM → Roles → Create role → AWS service → EC2), name `secureflow-ec2`, with the
managed policy `AmazonEC2ContainerRegistryReadOnly`. The server pulls images with it; no keys on disk.

**Launch the instance** (EC2 → Launch instance):

| Setting | Value |
|---|---|
| AMI | Ubuntu Server 24.04 LTS (x86_64) |
| Type | `c7i-flex.large` (2 vCPU, 4 GB) or `m7i-flex.large` (2 vCPU, 8 GB), both Free-plan eligible |
| Key pair | Create one (ED25519), keep the `.pem` file safe |
| Security group | SSH 22 from **My IP**; HTTP 80 and HTTPS 443 from anywhere |
| Storage | 30 GB gp3 |
| Advanced → IAM instance profile | `secureflow-ec2` |

**Elastic IP** (EC2 → Elastic IPs → Allocate → Associate with the instance): a fixed public address.
Without it the address changes each time the instance is stopped and started.

**Domain**: point a name at the Elastic IP, for example a free `<name>.duckdns.org` subdomain
(duckdns.org: sign in, add a subdomain, set its IP). Check with `nslookup <name>.duckdns.org`.

**Set up** (from your PC):

```powershell
ssh -i secureflow.pem ubuntu@<elastic-ip>
```

```bash
curl -fsSLO https://raw.githubusercontent.com/NaniCSK/secureFlow/main/deploy/server-setup.sh
less server-setup.sh            # read before running
sudo bash server-setup.sh
exit                            # log in again so the docker group applies
```

Then fill in `DOMAIN`, `REGISTRY` and (optionally) the Google client in `/opt/secureflow/.env`
(`nano /opt/secureflow/.env`). The secrets in it were generated on the server and are nowhere else.

## 5. Release and deploy

1. Publish images: push a tag (`git tag v1.0.0`, `git push origin v1.0.0`), or Actions → *Release images*
   → Run workflow (tag = short commit SHA).
2. On the server: `/opt/secureflow/deploy/deploy.sh v1.0.0`
3. Open `https://<DOMAIN>`. The first start takes a minute or two; Caddy gets the certificate on the
   first request.

Roll back: `deploy.sh <previous tag>`. Logs: `docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile app logs -f api-gateway`.

**Google login**: Google Cloud console → APIs & Services → Credentials → the OAuth client →
Authorized redirect URIs: add `https://<DOMAIN>/login/oauth2/code/google`.

## 6. Cost and clean-up

- The instance is billed per second while running: **stop it** when you are not using it
  (EC2 → Instance state → Stop). Data on the disk stays; the disk itself is billed while stopped.
- A public IPv4 address (the Elastic IP) is billed by the hour, attached or not.
- When finished: terminate the instance, release the Elastic IP, delete the ECR repositories and the
  snapshots/volumes left behind, delete the IAM roles and the OIDC provider.

## Why it is built this way

- **One VM with Compose instead of EKS/ECS**: the same files as local development, and the EKS control
  plane alone costs about $73 a month. Kubernetes is the next step (k3s on this instance).
- **Images built in CI, not on the server**: the server needs no JDK, Node or source code, and every
  server runs exactly the image that was tested.
- **OIDC and instance roles instead of access keys**: nothing long-lived to leak.
- **Caddy in front of nginx**: Caddy only does TLS (automatic certificates); nginx keeps serving the
  app and routing exactly as in local Docker, so the two environments differ in one layer only.
- **Security group instead of ufw**: Docker publishes ports with its own iptables rules, which bypass
  ufw; the security group sits outside the instance and cannot be bypassed from inside it.
- **Known limits**: one instance is a single point of failure; backups stay on the same disk until they
  are copied to S3; Kafka and PostgreSQL are self-managed (RDS would add managed backups and patching).
