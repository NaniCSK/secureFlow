# SecureFlow — Project Service Documentation

## 1. Overview

The Project Service manages projects, project membership, tasks and task workflow inside an organization.

It is built with Java 21 and Spring Boot 4.1.0, with PostgreSQL as its database.

The service provides:
- Project CRUD and project status
- Project membership with project-level roles
- Task CRUD, assignment and workflow status
- Organization (tenant) isolation
- Project-level authorization
- Pagination, filtering, search and sorting for projects and tasks
- A consistent JSON error format
- Swagger/OpenAPI documentation
- Kafka events (`ProjectCreated`, `TaskAssigned`)

**Service configuration**

| Property | Value |
|---|---|
| Service | Project Service |
| Port | 8083 |
| Database | PostgreSQL |
| Database name | project_db |
| Java | 21 |
| Framework | Spring Boot 4.1.0 |
| ORM | Spring Data JPA / Hibernate |
| Authentication | JWT (OAuth2 Resource Server) |
| API docs | `http://localhost:8083/swagger-ui.html` |

**Environment variables**

| Variable | Purpose |
|---|---|
| `DB_URL` | JDBC URL (defaults to `jdbc:postgresql://localhost:5433/project_db`) |
| `DB_USERNAME`, `DB_PASSWORD` | Database credentials |
| `JWT_SECRET` | Shared JWT signing secret (at least 32 bytes) |
| `INTERNAL_API_SECRET` | Key sent as `X-Internal-API-Key` to User Service |

---

## 2. Architecture

1. The client sends the JWT issued by the Auth Service.
2. The Project Service validates the JWT with the shared signing secret.
3. The JWT subject (the Auth Service user ID) is sent to User Service: `GET /internal/users/{authUserId}`.
4. User Service returns the user's profile ID, organization, active flag and roles.
5. The Project Service checks the organization and the user's project role, then reads or writes its own tables.

### Identifiers

| ID | Where it comes from | Used for |
|---|---|---|
| Auth user ID | JWT subject | Identifying the caller; adding members; assigning tasks |
| User profile ID | User Service | `ownerId`, `assignedTo`, `createdBy`, member `userId` |

---

## 3. Domain model

### Project
`id`, `name`, `description`, `organizationId`, `ownerId`, `status`, `startDate`, `dueDate`, `createdAt`, `updatedAt`

Project status: `PLANNING` → `ACTIVE` → `ON_HOLD` / `COMPLETED` / `CANCELLED`

### ProjectMember
`id`, `projectId`, `userId`, `role`, `joinedAt` — unique on (`projectId`, `userId`).

Project roles: `PROJECT_ADMIN`, `EDITOR`, `VIEWER`

### Task
`id`, `title`, `description`, `projectId`, `assignedTo`, `createdBy`, `status`, `priority`, `dueDate`, `createdAt`, `updatedAt`

Task status: `TODO`, `IN_PROGRESS`, `IN_REVIEW`, `BLOCKED`, `COMPLETED`, `CANCELLED`
Task priority: `LOW`, `MEDIUM` (default), `HIGH`, `URGENT`

---

## 4. Authorization

Every request first checks that the caller is **active** and **belongs to an organization**. A project from another organization is reported as **404 Not Found**, so its existence is not revealed. Passing another organization's `organizationId` as a parameter returns **403**.

| Action | Owner | PROJECT_ADMIN | EDITOR | VIEWER | ORG_ADMIN / SUPER_ADMIN (not a member) | Other users in the organization |
|---|---|---|---|---|---|---|
| List / view projects | ✅ | ✅ | ✅ | ✅ | ✅ (all projects) | ❌ |
| Update project, change project status | ✅ | ✅ | ✅ | ❌ | ❌ | ❌ |
| Delete project | ✅ | ✅ | ❌ | ❌ | ❌ | ❌ |
| List members, list / view tasks | ✅ | ✅ | ✅ | ✅ | ✅ | ❌ |
| Add / remove members, change member roles | ✅ | ✅ | ❌ | ❌ | ❌ | ❌ |
| Leave a project | — | ✅ | ✅ | ✅ | — | — |
| Create, update, delete, assign tasks; change task status | ✅ | ✅ | ✅ | ❌ | ❌ | ❌ |

Additional rules:
- The creator of a project becomes its owner and is stored as a `PROJECT_ADMIN` member.
- The owner cannot be removed and their role cannot be changed.
- New members must be active and in the project's organization; adding an existing member returns **409**.
- A task can only be assigned to an active project member (or the owner) in the same organization.
- Deleting a project also deletes its tasks and members.

> A project, its members and its tasks are visible only to the owner, the project's members, and organization admins (ORG_ADMIN / SUPER_ADMIN). The project list returns only those projects. Organization admins can see everything but need a project role to change anything.

---

## 5. Endpoints

All endpoints need `Authorization: Bearer <JWT>`.

### Projects — `/api/projects`

| Method | Path | Description |
|---|---|---|
| POST | `/api/projects` | Create a project |
| GET | `/api/projects?organizationId=` | Page through the projects you can see |
| GET | `/api/projects/{projectId}?organizationId=` | Get one project |
| PUT | `/api/projects/{projectId}?organizationId=` | Update name, description and dates |
| PATCH | `/api/projects/{projectId}/status?organizationId=` | Change status: `{"status":"ACTIVE"}` |
| DELETE | `/api/projects/{projectId}?organizationId=` | Delete project, tasks and members |

List filters: `status`, `search` (name/description, case-insensitive).
Sort fields: `createdAt` (default), `updatedAt`, `name`, `dueDate`, `startDate`, `status`.

### Members — `/api/projects/{projectId}/members`

| Method | Path | Description |
|---|---|---|
| GET | `/members` | List members (owner flagged with `"owner": true`) |
| POST | `/members` | Add: `{"authUserId":"...","role":"EDITOR"}` (role defaults to `VIEWER`) |
| PATCH | `/members/{userId}` | Change role: `{"role":"PROJECT_ADMIN"}` |
| DELETE | `/members/{userId}` | Remove a member, or leave the project |

`{userId}` is the member's User Service profile ID, as returned by the list.

### Tasks — `/api/tasks`

| Method | Path | Description |
|---|---|---|
| POST | `/api/tasks` | Create: `{"title":"...","projectId":"...","priority":"HIGH"}` |
| GET | `/api/tasks?projectId=` | Page through a project's tasks |
| GET | `/api/tasks/{taskId}?projectId=` | Get one task |
| PUT | `/api/tasks/{taskId}?projectId=` | Update title, description, priority, due date |
| PATCH | `/api/tasks/{taskId}/assignment?projectId=` | Assign: `{"assigneeAuthUserId":"..."}` |
| PATCH | `/api/tasks/{taskId}/status?projectId=` | Change status: `{"status":"IN_PROGRESS"}` |
| DELETE | `/api/tasks/{taskId}?projectId=` | Delete a task |

List filters: `status`, `priority`, `assignedTo` (profile ID), `search` (title/description).
Sort fields: `createdAt` (default), `updatedAt`, `title`, `dueDate`, `status`, `priority`.

### Paging

List endpoints accept `page` (default `0`), `size` (default `20`, max `100`), `sortBy` and `direction` (`asc` / `desc`, default `desc`) and return:

```json
{
  "content": [ ... ],
  "page": 0,
  "size": 20,
  "totalElements": 42,
  "totalPages": 3,
  "last": false
}
```

---

## 6. Error format

Every error uses the same JSON shape as the API Gateway:

```json
{
  "timestamp": "2026-12-04T10:15:30Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/projects",
  "fieldErrors": {
    "name": "Project name is required"
  }
}
```

| Situation | Status |
|---|---|
| Invalid body (`@Valid`) | 400, with `fieldErrors` |
| Malformed JSON, unknown enum, invalid UUID, missing parameter, bad paging | 400 |
| Missing or invalid JWT | 401 |
| Inactive user, no organization, wrong organization, insufficient project role | 403 |
| Project, task, member or user not found | 404 |
| Duplicate member | 409 |
| User Service unreachable | 503 |
| Anything unexpected | 500 (no internal details) |

---

## 7. Events

The service publishes to `secureflow.project-events` (3 partitions, key = `projectId`) after the
database transaction commits. Details: [event-driven-architecture.md](event-driven-architecture.md).

| Event | When |
|---|---|
| `ProjectCreated` | A project is created |
| `TaskAssigned` | A task's assignee changes (not when it is set to the same person) |

Kafka settings are in `application.properties` (`spring.kafka.*`, `bootstrap-servers=localhost:9092`).

---

## 8. Testing

```bash
./mvnw test -Dtest='*Test,!ProjectServiceApplicationTests'
```

| Test class | Covers |
|---|---|
| `ProjectServiceAuthorizationTest` | Project update/delete/status permissions, organization checks, owner membership, date validation |
| `ProjectMemberServiceTest` | Adding, changing and removing members; organization, duplicate and owner rules |
| `TaskServiceTest` | Task CRUD, workflow, assignment rules, paging validation, inactive / no-organization / cross-organization callers |
| `ProjectApiTest` | HTTP layer: 401 without JWT, request validation, parameter binding, error format and status mapping |
| `ProjectSearchRepositoryTest` | Project visibility and project/task search filters, run against an in-memory H2 database |

`ProjectServiceApplicationTests.contextLoads` needs a running PostgreSQL and the environment variables above.

---

## 9. Future improvements

- Enforce allowed task status transitions (for example `COMPLETED` → `TODO`)
- Outbox pattern, so events are not lost when Kafka is down
- Integration tests against PostgreSQL with Testcontainers (Day 9)
