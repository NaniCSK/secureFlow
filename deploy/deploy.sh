#!/usr/bin/env bash
# Deploy (or roll back to) a version of SecureFlow on the server.
#
#   deploy/deploy.sh v1.0.0      # run that release
#   deploy/deploy.sh             # re-deploy the IMAGE_TAG already in .env
#
# Steps: update the compose files from git, write IMAGE_TAG to .env, pull the images from ECR,
# recreate the containers that changed, and wait until every container is healthy.
# Rolling back is the same command with the previous tag.
set -euo pipefail

APP_DIR=$(cd "$(dirname "$0")/.." && pwd)
cd "$APP_DIR"

COMPOSE=(docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile app)

if [[ $# -ge 1 ]]; then
  sed -i "s|^IMAGE_TAG=.*|IMAGE_TAG=$1|" .env
fi
TAG=$(grep '^IMAGE_TAG=' .env | cut -d= -f2)
[[ -n "$TAG" ]] || { echo "IMAGE_TAG is empty in .env" >&2; exit 1; }

# Docker asks the ECR credential helper for the registry's login; the helper uses the instance's
# IAM role. Only for REGISTRY: Docker Hub images (postgres, kafka, caddy) are pulled anonymously.
REGISTRY=$(grep '^REGISTRY=' .env | cut -d= -f2)
[[ -n "$REGISTRY" ]] || { echo "REGISTRY is empty in .env" >&2; exit 1; }
mkdir -p ~/.docker
echo "{ \"credHelpers\": { \"$REGISTRY\": \"ecr-login\" } }" > ~/.docker/config.json

echo "==> updating compose files"
git pull --ff-only --quiet

echo "==> pulling images $TAG"
"${COMPOSE[@]}" pull --quiet

echo "==> starting"
"${COMPOSE[@]}" up -d --remove-orphans --wait --wait-timeout 300

echo "==> running"
"${COMPOSE[@]}" ps --format 'table {{.Service}}\t{{.Status}}'

# remove images no container uses any more (old versions), keep the disk small
docker image prune -af --filter "until=168h" >/dev/null
echo "Deployed $TAG"
