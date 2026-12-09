#!/usr/bin/env bash
# One-time setup of a fresh Ubuntu 24.04 EC2 instance for SecureFlow.
#
#   curl -fsSLO https://raw.githubusercontent.com/NaniCSK/secureFlow/main/deploy/server-setup.sh
#   less server-setup.sh          # read it first
#   sudo bash server-setup.sh
#
# What it does (safe to run again):
#   1. installs security updates and turns on automatic security updates
#   2. adds 2 GB of swap (a safety net for the JVMs, not a replacement for RAM)
#   3. installs Docker Engine + the Compose plugin from Docker's apt repository
#   4. installs the ECR credential helper: Docker then pulls from ECR with the instance's IAM role,
#      so no AWS keys are ever stored on the server
#   5. clones the repository to /opt/secureflow and creates .env with freshly generated secrets
#   6. schedules a nightly database backup
#
# The firewall is the EC2 security group (22 from your IP, 80/443 from anywhere). ufw is not used:
# Docker writes its own iptables rules for published ports and would bypass it anyway.
set -euo pipefail

APP_DIR=/opt/secureflow
APP_USER=${SUDO_USER:-ubuntu}
REPO_URL=${REPO_URL:-https://github.com/NaniCSK/secureFlow.git}

if [[ $EUID -ne 0 ]]; then
  echo "Run with sudo." >&2
  exit 1
fi

echo "==> 1/6 updates"
export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get upgrade -yq
apt-get install -yq ca-certificates curl git gnupg unattended-upgrades amazon-ecr-credential-helper
dpkg-reconfigure -f noninteractive unattended-upgrades

echo "==> 2/6 swap"
if ! swapon --show | grep -q /swapfile; then
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
  # use swap only when memory is really short
  echo 'vm.swappiness=10' > /etc/sysctl.d/99-swappiness.conf
  sysctl -q --system
fi

echo "==> 3/6 docker"
if ! command -v docker >/dev/null; then
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  . /etc/os-release
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -q
  apt-get install -yq docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
usermod -aG docker "$APP_USER"
# keep container logs from filling the disk
if [[ ! -f /etc/docker/daemon.json ]]; then
  echo '{ "log-driver": "json-file", "log-opts": { "max-size": "10m", "max-file": "3" } }' > /etc/docker/daemon.json
  systemctl restart docker
fi

echo "==> 4/6 ECR credential helper"
# installed above (amazon-ecr-credential-helper); deploy.sh points Docker at it for REGISTRY only
command -v docker-credential-ecr-login >/dev/null

echo "==> 5/6 application files"
if [[ ! -d "$APP_DIR/.git" ]]; then
  git clone --quiet "$REPO_URL" "$APP_DIR"
  chown -R "$APP_USER:$APP_USER" "$APP_DIR"
fi
if [[ ! -f "$APP_DIR/.env" ]]; then
  secret() { openssl rand -base64 48 | tr -d '\n/+=' | cut -c1-48; }
  sed -e "s|^JWT_SECRET=.*|JWT_SECRET=$(secret)|" \
      -e "s|^INTERNAL_API_SECRET=.*|INTERNAL_API_SECRET=$(secret)|" \
      -e "s|^POSTGRES_PASSWORD=.*|POSTGRES_PASSWORD=$(secret)|" \
      "$APP_DIR/deploy/production.env.example" > "$APP_DIR/.env"
  chown "$APP_USER:$APP_USER" "$APP_DIR/.env"
  chmod 600 "$APP_DIR/.env"
  echo "    created $APP_DIR/.env with new secrets: now set DOMAIN, REGISTRY and IMAGE_TAG in it"
fi

echo "==> 6/6 nightly backup (03:15 server time)"
install -d -o "$APP_USER" -g "$APP_USER" "$APP_DIR/backups"
echo "15 3 * * * $APP_USER $APP_DIR/deploy/backup.sh >> $APP_DIR/backups/backup.log 2>&1" > /etc/cron.d/secureflow-backup

echo
echo "Done. Log out and back in (docker group), edit $APP_DIR/.env, then run:"
echo "    $APP_DIR/deploy/deploy.sh <image tag>"
