# Operations: Docker, tests, CI, health and logging

## Docker

| File | What it does |
|---|---|
| `services/<service>/Dockerfile` | Two stages: Maven build on JDK 21, then a JRE 21 Alpine image running as a non-root user. `HEALTHCHECK` calls `/actuator/health/readiness`. |
| `frontend/secureflow-ui/Dockerfile` | `ng build --configuration production`, served by nginx. |
| `frontend/secureflow-ui/nginx.conf` | Serves the SPA, forwards `/api/` to the gateway, adds security headers, caches hashed assets. |
| `docker-compose.yml` | PostgreSQL and Kafka always; the six app containers only with `--profile app`. |
| `infrastructure/postgres-init.sql` | Creates `user_db`, `project_db` and `notification_db` the first time the volume is created. |

```powershell
docker compose up -d                          # infrastructure only (for IDE development)
docker compose --profile app up -d --build    # the whole stack
docker compose --profile app ps               # health of every container
docker compose --profile app logs -f api-gateway
docker compose --profile app down             # stop (add -v to also delete the data volumes)
```

Ports on the host: frontend 4200 (also serves Google login at /oauth2/**), gateway 8090 (bound to 127.0.0.1), PostgreSQL 5433, Kafka 9092.
Containers start in order of health: PostgreSQL and Kafka, then auth, user, project and notification, then the gateway, then the frontend.

Kafka has two listeners: `localhost:9092` for programs on the host (the IDE) and `kafka:29092` for containers.

Keycloak is not part of the compose file. To use Keycloak SSO from the containers, run Keycloak on the host
(port 8080) and set `KEYCLOAK_CLIENT_SECRET` in `.env`. Auth Service starts without Keycloak; only the SSO
button needs it.

## Configuration

Every setting comes from an environment variable with a local-development default, so the IDE needs no setup
beyond `JWT_SECRET`, `INTERNAL_API_SECRET`, `DB_USERNAME` and `DB_PASSWORD`. Compose reads `.env`
(template: `.env.example`; `.env` is gitignored). Commonly changed:

| Variable | Default | Used by |
|---|---|---|
| `JWT_SECRET` | none (required) | all services |
| `INTERNAL_API_SECRET` | none (required) | auth, user, project, notification |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | `localhost:5433/<service>_db` | services with a database |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | user, project, notification |
| `AUTH_SERVICE_URL`, `USER_SERVICE_URL`, … | `http://localhost:808x` | gateway, internal clients |
| `CORS_ALLOWED_ORIGINS` / `FRONTEND_URL` | `http://localhost:4200` | gateway / auth |
| `RATE_LIMIT_MAX_REQUESTS` | `300` per minute per client | gateway |
| `TRUST_FORWARDED_FOR` | `false` (`true` behind our nginx) | gateway |
| `JWT_EXPIRATION_MS`, `REFRESH_TOKEN_EXPIRATION_MS` | 1 hour, 7 days | auth |
| `LOG_LEVEL`, `APP_LOG_LEVEL` | `INFO` | all services |
| `API_DOCS_ENABLED` | `true` (compose: `false`) | Swagger UI in auth and project |

## Health checks

| Endpoint | Meaning |
|---|---|
| `/actuator/health/liveness` | The process is running. A failure means restart it. |
| `/actuator/health/readiness` | It can serve requests: includes the database for every service that has one. |
| `/actuator/health` | Overall status, without details. |

Only `health` and `info` are exposed; everything else under `/actuator` needs authentication.

## Logging and correlation IDs

Each request gets an `X-Correlation-ID`. The gateway creates it (or keeps a well-formed one sent by the client:
8–64 letters, digits or dashes; anything else is replaced so it cannot inject fake log lines). It is returned
in the response, forwarded to the service, passed on by the service-to-service clients, written into every
Kafka event (`correlationId`), and set again by the notification consumer. Every log line shows it:

```
INFO 1 --- [project-service] [nio-8083-exec-3] [6f1c…] c.s.p.logging.CorrelationIdFilter : POST /api/projects -> 201 (38 ms)
```

To follow one user action across all services: `docker compose --profile app logs | Select-String <id>`.

Unexpected errors are logged with their stack trace; clients only see a generic message.

## Tests

```powershell
cd services/project-service; ./mvnw test      # any service
cd frontend/secureflow-ui; npx ng test --watch=false
```

The integration tests (`*IntegrationTest`) start real PostgreSQL and Kafka containers with Testcontainers, so
Docker must be running; nothing else is needed (no local services or databases).

| Area | Where |
|---|---|
| Authentication (register, login, refresh rotation, logout, token tampering, error responses) | `auth-service`: `AuthServiceIntegrationTest`, `AuthApiSecurityTest`, `JwtServiceTest`, `AuthServiceTest`, `RefreshTokenServiceTest` |
| Gateway (JWT check at the edge, routing, public paths, rate limiting, correlation ID) | `api-gateway`: `GatewayProxyTest`, `RateLimitFilterTest` |
| Authorization (RBAC matrix, privilege escalation) | `user-service`: `UserAuthorizationServiceTest`; `project-service`: `ProjectServiceAuthorizationTest`, `ProjectMemberServiceTest`, `TaskServiceTest` |
| Tenant isolation on real data | `UserServiceIntegrationTest`, `ProjectServiceIntegrationTest`, `NotificationServiceIntegrationTest` |
| Kafka (events published after commit, consumed exactly once, broken messages to the DLT) | `ProjectServiceIntegrationTest`, `UserServiceIntegrationTest`, `NotificationServiceIntegrationTest` |

## CI (GitHub Actions)

`.github/workflows/ci.yml` runs on every push to `main` and every pull request:

1. **backend**: `mvnw verify` for each service in parallel (unit and Testcontainers integration tests).
2. **frontend**: `npm ci`, `npm audit` (fails on high or critical advisories in runtime dependencies), unit tests, production build.
3. **docker**: builds every image as compose does, scans it with Trivy (fails on fixable critical vulnerabilities). Nothing is pushed.
4. **compose**: `docker compose config` must stay valid.
5. **secrets**: gitleaks scans the whole git history, so a key that was committed and later deleted
   still fails the build. The only exception, in `.gitleaks.toml`, is the placeholder JWT secret the
   integration tests use.

To run the same scan locally (Docker, from the repository root):

```bash
docker run --rm -v "$PWD:/repo:ro" ghcr.io/gitleaks/gitleaks:v8.30.1 git /repo --config /repo/.gitleaks.toml --redact
```

Third-party actions are pinned to commit SHAs. `.github/dependabot.yml` opens weekly update PRs for Maven,
npm, Docker base images and the actions themselves.
