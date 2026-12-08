# SecureFlow — User Service Documentation

## 1. Overview

The User Service is responsible for managing users, organizations, roles, and organization-level access control within SecureFlow.

It is built using Java 21 and Spring Boot 4.1.0, with PostgreSQL as its database.

The service provides:
- User profile management
- Organization management
- Role-based access control (RBAC)
- Organization-level user access
- Multi-tenant data isolation
- JWT-based authentication
- Integration with the Auth Service
- Pagination, search, and sorting for organization users
- Changing a user's organization roles
- Kafka events (`UserInvited`, `RoleChanged`)

**Service configuration**

| Property | Value |
|---|---|
| Service | User Service |
| Port | 8082 |
| Database | PostgreSQL |
| Database name | user_db |
| Java | 21 |
| Framework | Spring Boot 4.1.0 |
| ORM | Spring Data JPA / Hibernate |
| Authentication | JWT |
| Build tool | Maven |

---

## 2. Architecture

The User Service operates independently and communicates with the Auth Service when verifying user accounts.

### Service interaction

1. A client authenticates through the Auth Service.
2. The Auth Service generates a JWT.
3. The client sends the JWT when accessing protected User Service endpoints.
4. The User Service validates the JWT using the shared JWT signing secret.
5. The User Service identifies the requesting user from the JWT subject.
6. The authorization service checks the user's organization and permissions.
7. The User Service retrieves or modifies the relevant database records.
8. During user creation, the User Service verifies the account with the Auth Service through its internal API.

### Auth Service integration

The User Service communicates with the Auth Service using:

`GET /internal/users/{id}`

The request includes the internal API key:

`X-Internal-API-Key`

The Auth Service verifies the internal credentials and returns the account details.

The User Service checks:
- Auth user ID
- Email address
- Account status

Only verified active accounts can be linked to new User Service profiles.

---

## 3. Database Design

The User Service uses three primary entities.

### 3.1 Organization

Represents an organization or tenant within SecureFlow.

Main attributes:

| Field | Description |
|---|---|
| id | Unique organization UUID |
| name | Organization name |
| description | Organization description |
| createdAt | Creation timestamp |
| updatedAt | Last modification timestamp |

Organization names are unique.

### 3.2 User

Represents a user's profile within an organization.

Main attributes:

| Field | Description |
|---|---|
| id | User Service UUID |
| authUserId | Corresponding Auth Service user UUID |
| name | User's full name |
| email | User email address |
| organization | Associated organization |
| roles | Assigned roles |
| active | Account activation status |
| createdAt | Creation timestamp |
| updatedAt | Last modification timestamp |

The `authUserId` field links the User Service profile to the Auth Service account.

The Auth Service ID and User Service ID are maintained separately.

### 3.3 Role

Defines the permissions available within SecureFlow.

Supported roles:

| Role | Description |
|---|---|
| SUPER_ADMIN | Platform-level administrator |
| ORG_ADMIN | Organization administrator |
| MANAGER | Organization management role |
| MEMBER | Standard organization member |
| VIEWER | Read-oriented organization role |

### 3.4 Entity relationships

- One organization can have multiple users.
- A user belongs to an organization.
- A user can have multiple roles.
- A role can be assigned to multiple users.
- Each User Service profile is linked to its Auth Service account through `authUserId`.

The user-role relationship uses a many-to-many association.

The organization-user relationship uses a many-to-one association from User to Organization.

---

## 4. Role-Based Access Control

The User Service uses Spring Security and method-level authorization to enforce permissions.

The authorization logic is implemented in `UserAuthorizationService`.

### Permission overview

| Role | View organization users | Create users |
|---|---|---|
| SUPER_ADMIN | Allowed | Not established in current implementation |
| ORG_ADMIN | Own organization | Own organization |
| MANAGER | Own organization | Not allowed |
| MEMBER | Subject to user-level authorization | Not allowed |
| VIEWER | Own organization | Not allowed |

Additional authorization checks ensure that users cannot access profiles outside their permitted organization.

The current implementation explicitly permits ORG_ADMIN to create users within their own organization.

---

## 5. Multi-Tenancy and Data Isolation

SecureFlow uses organization-based multi-tenancy.

Each organization represents a separate tenant.

### Tenant isolation rules

1. Every user profile is associated with an organization.
2. Organization user queries are restricted by organization ID.
3. Authorization is checked before organization-level user data is returned.
4. Users cannot retrieve organization data without the required permissions.
5. User creation requires the requester to have the appropriate organization-level permissions.

### Example

Consider two organizations:

**SecureFlow Labs**
- Admin User
- Sai Kiran
- Test Member

**SecureFlow Technologies**
- John

An administrator belonging to SecureFlow Labs cannot retrieve the user records of SecureFlow Technologies.

The service returns `403 Forbidden` when an unauthorized cross-organization request is made.

---

## 6. API Endpoints

The following endpoints are confirmed in the current User Service implementation.

### 6.1 Get user by ID

**GET**

`/api/users/{id}`

Retrieves an individual user profile.

Requires:
- Valid JWT
- Permission to view the requested profile

### 6.2 Get users by organization

**GET**

`/api/organizations/{organizationId}/users`

Retrieves users belonging to a particular organization.

Requires:
- Valid JWT
- Organization-level viewing permission

Supported query parameters:

| Parameter | Default | Description |
|---|---|---|
| page | 0 | Zero-based page number |
| size | 10 | Number of records per page |
| search | None | Searches user name or email |
| sortBy | name | Field used for sorting |
| direction | asc | Sorting direction |

Allowed sorting fields:
- name
- email
- createdAt
- updatedAt

Maximum page size: 100.

**Example request**

`GET /api/organizations/{organizationId}/users?page=0&size=10&search=sai&sortBy=name&direction=asc`

### Example response

```json
{
  "content": [
    {
      "id": "94a76b2e-249d-484d-89f9-32a96a706327",
      "name": "Sai Kiran",
      "email": "chavidisaikiran@gmail.com",
      "organizationId": "2b2f3d15-c7d7-4f5d-a225-c218556c00d0",
      "organizationName": "SecureFlow Labs",
      "roles": ["MEMBER"],
      "active": true
    }
  ],
  "page": 0,
  "size": 10,
  "totalElements": 1,
  "totalPages": 1,
  "last": true
}
```

### 6.3 Create user

**POST**

`/api/users`

Creates a user profile within an organization.

Requires:
- Valid JWT
- Organization administrator permissions
- Existing organization
- Valid Auth Service account

Example request:

```json
{
  "name": "Test Member",
  "email": "member.test@secureflow.com",
  "authUserId": "AUTH_USER_UUID",
  "organizationId": "ORGANIZATION_UUID"
}
```

New profiles receive the default MEMBER role.

Successful creation returns HTTP `201 Created` and publishes a `UserInvited` event.

### 6.4 Change a user's roles

**PUT**

`/api/users/{id}/roles`

Replaces all of the user's organization roles and publishes a `RoleChanged` event (only when the roles
actually change).

```json
{
  "roles": ["MANAGER"]
}
```

| Rule | Result |
|---|---|
| ORG_ADMIN, target in the same organization | Allowed |
| SUPER_ADMIN | Allowed for any user and role |
| ORG_ADMIN granting `SUPER_ADMIN` | 403 |
| Changing your own roles | 403 |
| Other roles, or a user in another organization | 403 |
| Empty list | 400 |
| Unknown user | 404 |

---

### 6.5 Current user

**GET** `/api/users/me`

Returns the caller's own profile (looked up by the JWT subject). `404 "No user profile yet"` means
the account exists in Auth Service but has no organization yet; the frontend shows onboarding.
`UserResponse` includes both `id` (profile ID) and `authUserId`.

### 6.6 Organizations

| Endpoint | Who |
|---|---|
| `GET /api/organizations` | everyone: own organization; SUPER_ADMIN: all; no profile: empty list |
| `GET /api/organizations/{id}` | members of that organization, SUPER_ADMIN |
| `POST /api/organizations` | a user without an organization; they become its ORG_ADMIN (profile linked to their Auth ID) |
| `PUT /api/organizations/{id}` | ORG_ADMIN of that organization, SUPER_ADMIN |
| `DELETE /api/organizations/{id}` | SUPER_ADMIN |

Before Day 8 these endpoints had no checks, and creating an organization did not store the
creator's Auth ID, so the new admin could not be found by their JWT. Covered by `OrganizationServiceTest`.

### 6.7 Events

Published to `secureflow.user-events` (3 partitions, key = `userId`) after the transaction commits.
Details: [event-driven-architecture.md](event-driven-architecture.md).

| Event | Payload |
|---|---|
| `UserInvited` | `userId`, `name`, `organizationName`, `roles` |
| `RoleChanged` | `userId`, `previousRoles`, `newRoles` |

---

## 7. Validation and Error Handling

The service uses Jakarta Bean Validation for request validation.

The CreateUserRequest DTO validates:
- Name must not be blank.
- Email must not be blank.
- Email must have a valid format.
- Auth User ID is required.
- Organization ID is required.

The service also performs business-level checks for:
- Duplicate email addresses
- Duplicate Auth User IDs
- Missing organizations
- Missing default roles
- Invalid account status
- Unauthorized organization access

Business errors are raised as `ResponseStatusException`. A global exception handler (`exception/GlobalExceptionHandler`) turns every error into the same JSON shape used by the API Gateway and the Project Service:

```json
{
  "timestamp": "2026-12-04T10:15:30Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/users",
  "fieldErrors": {
    "email": "Email must be valid"
  }
}
```

| Situation | Status |
|---|---|
| Invalid body (`@Valid`) | 400, with `fieldErrors` |
| Malformed JSON, invalid UUID, missing parameter | 400 |
| Business errors (`ResponseStatusException`) | The exception's status and reason |
| Unknown user on `GET /internal/users/{authUserId}` | 404 |
| Anything unexpected | 500, without internal details |

`GET /internal/users/{authUserId}` returns `organizationId: null` for a user without an organization, and callers decide how to respond (Project Service returns 403).

---

## 8. Security Implementation

### JWT authentication

The User Service validates JWTs using Spring Security's OAuth2 Resource Server support.

The JWT subject identifies the Auth Service user UUID.

The same signing secret is configured across the relevant services so that tokens issued by the Auth Service can be validated by the User Service and API Gateway.

### Internal API security

Communication with the Auth Service uses a separate internal API key.

Configuration:

```properties
auth.service.url=http://localhost:8081
auth.service.internal-api-secret=${INTERNAL_API_SECRET}
```

The internal secret must match the configured Auth Service secret.

Secrets should be supplied through environment variables rather than committed to source control.

---

## 9. Testing and Verification

The following functionality has been verified using Postman.

| Test | Result |
|---|---|
| User profile creation | Passed |
| Auth Service account verification | Passed |
| JWT authentication | Passed |
| Organization user listing | Passed |
| Organization-level access restriction | Passed |
| MEMBER user creation restriction | Passed |
| Pagination | Passed |
| Search by name | Passed |
| Invalid page size | Passed |
| Invalid sorting field | Passed |
| Negative page number | Passed |

### Verified authorization scenarios

**Scenario 1 — Organization administrator creates a user**

Expected: `201 Created`

Actual: Passed.

**Scenario 2 — Member attempts to create a user**

Expected: `403 Forbidden`

Actual: Passed.

**Scenario 3 — Administrator attempts to access another organization's users**

Expected: `403 Forbidden`

Actual: Passed.

### Build verification

Unit tests (no database or Kafka needed):

```bash
./mvnw test -Dtest='GlobalExceptionHandlerTest,UserServiceEventsTest'
```

| Test class | Covers |
|---|---|
| `GlobalExceptionHandlerTest` | Error response format and status mapping |
| `UserServiceEventsTest` | `UserInvited` / `RoleChanged` publishing, role-change permissions |

---

## 10. Configuration and Execution

### Database configuration

```properties
spring.datasource.url=jdbc:postgresql://localhost:5433/user_db
spring.datasource.username=${DB_USERNAME}
spring.datasource.password=${DB_PASSWORD}
spring.datasource.driver-class-name=org.postgresql.Driver
spring.jpa.hibernate.ddl-auto=update
spring.jpa.show-sql=true
```

### Running the service

Start PostgreSQL and ensure the Auth Service is running.

Set the required environment variables:

```text
DB_USERNAME=secureflow
DB_PASSWORD=secureflow
INTERNAL_API_SECRET=<configured-internal-secret>
JWT_SECRET=<shared-jwt-secret>
```

Run the application using IntelliJ IDEA or Maven:

```bash
mvn spring-boot:run
```

The service will be available at:

`http://localhost:8082`

Health endpoint:

`http://localhost:8082/actuator/health`

Expected response:

```json
{
  "status": "UP"
}
```

---

## 11. Future Improvements

The following items are not considered complete in the current implementation:

1. Full RBAC testing across all five roles (role changes are covered by `UserServiceEventsTest`).
2. Expanded tenant-isolation security testing.
3. Additional API documentation and endpoint coverage.
4. More comprehensive automated integration and security tests.
5. Review of SUPER_ADMIN permissions and platform-wide access rules.

---

## 12. Summary

The SecureFlow User Service provides organization-based user management with JWT authentication, role-based access control, Auth Service integration, and tenant-level data isolation.

The implementation supports user profile creation, organization-level user retrieval, search, pagination, sorting, and authorization checks.

It forms the foundation for the Project Service, which will use organization and user information to enforce project-level access and membership permissions.
