# SecureFlow API Gateway

## Overview

SecureFlow uses Spring Cloud Gateway as the single backend entry point for client requests.

The API Gateway runs on port `8090` and routes requests to the appropriate backend microservice.

```text
Client
   |
   v
API Gateway :8090
   |
   +---- /api/auth/** --------> Auth Service :8081
   |
   +---- /api/users/**, /api/organizations/** -> User Service :8082
   |
   +---- /api/projects/**, /api/tasks/** -----> Project Service :8083
   |
   +---- /api/notifications/** -> Notification Service :8084
```

## Routes

| Path | Service |
|---|---|
| `/api/auth/**` | Auth Service :8081 |
| `/api/users/**`, `/api/organizations/**` | User Service :8082 |
| `/api/projects/**`, `/api/tasks/**` | Project Service :8083 |
| `/api/notifications/**` | Notification Service :8084 |

The Angular app calls only these `/api/**` paths (through the `ng serve` proxy in development),
so it never talks to a service directly. See [frontend.md](frontend.md).

## CORS

Origin `http://localhost:4200`, methods `GET, POST, PUT, PATCH, DELETE, OPTIONS`, any header.
In development the proxy makes calls same-origin, so CORS matters only when the UI calls
`:8090` directly.

## Rate limiting

`RateLimitFilter` allows `gateway.rate-limit.max-requests` requests per client per minute
(env `RATE_LIMIT_MAX_REQUESTS`, default **300**). It used to be a constant 20, which a single
page load of the SPA (profile, projects, members, tasks, directory, notifications) could exhaust.
