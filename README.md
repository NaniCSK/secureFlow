# SecureFlow

## Multi-Tenant Identity & Workflow Platform

SecureFlow is a full-stack enterprise application designed to demonstrate
modern microservices architecture, secure authentication, authorization,
event-driven communication, and cloud-ready deployment.

The project is being built as a portfolio application to demonstrate
production-oriented backend and frontend engineering practices.

---

## Architecture

SecureFlow consists of an Angular frontend, Spring Boot microservices,
an API Gateway, PostgreSQL databases, and an event-driven communication
layer.

```text
Angular Frontend
       |
       v
API Gateway
       |
       +------------------+------------------+
       |                  |                  |
       v                  v                  v
Auth Service        User Service       Project Service
       |                  |                  |
       v                  v                  v
   auth_db             user_db          project_db
       |
       +------------------ Events ----------------+
                                                 |
                                                 v
                                               Kafka
                                                 |
                                                 v
                                      Notification Service
```

---

## Documentation

| Topic | Document |
|---|---|
| Angular frontend | [docs/frontend.md](docs/frontend.md) |
| API Gateway | [docs/api-gateway.md](docs/api-gateway.md) |
| Authentication, JWT, Google login | [docs/authentication.md](docs/authentication.md), [docs/jwt.md](docs/jwt.md), [docs/google-oauth-flow.md](docs/google-oauth-flow.md) |
| User Service | [docs/user-service.md](docs/user-service.md) |
| Project Service | [docs/project-service.md](docs/project-service.md) |
| Events and Kafka | [docs/event-driven-architecture.md](docs/event-driven-architecture.md) |
| Notification Service | [docs/notification-service.md](docs/notification-service.md) |

## Running locally

1. `docker compose up -d` (PostgreSQL on 5433, Kafka on 9092)
2. Start the services: API Gateway (8090), Auth (8081), User (8082), Project (8083), Notification (8084)
3. Frontend:

```powershell
cd frontend/secureflow-ui
npm install
npm start
```

Open http://localhost:4200. All API calls go through the gateway.
