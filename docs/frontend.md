# SecureFlow — Angular Frontend

## 1. Overview

`frontend/secureflow-ui` is the single-page app for SecureFlow.

- Angular 22 with standalone components, **zoneless** change detection and signals
- Angular Material (`azure-blue` theme)
- Reactive forms with client-side validation that mirrors the backend rules
- Talks to the backend **only through the API Gateway** (`/api/**`)

```text
Browser (localhost:4200)
   |
   |  /api/**   (ng serve proxy: proxy.conf.json)
   v
API Gateway :8090 ──> Auth :8081 / User :8082 / Project :8083 / Notification :8084
```

The one exception is the Google button: it is a full-page redirect to
`/oauth2/authorization/google` (proxied to Auth Service by the dev server or nginx), because the OAuth2 login flow
(redirects, session cookie, `state`) belongs to Auth Service, not to an XHR call.

## 2. Running

```powershell
cd frontend/secureflow-ui
npm install
npm start          # ng serve on http://localhost:4200 with the /api proxy
npm test           # unit tests (Vitest)
npx ng build       # production build in dist/
```

Backend: start Postgres, Kafka, then gateway, auth, user, project and notification services.
Notification Service needs `JWT_SECRET` and `INTERNAL_API_SECRET` (same values as Project Service),
because it now serves `/api/notifications` and checks the JWT itself.

## 3. Code layout

```text
src/app/
  core/
    config.ts            API base path, Google login URL
    models.ts            response types and enums (roles, statuses)
    auth.service.ts      tokens, decoded JWT, profile, login/register/refresh/logout
    auth.interceptor.ts  Bearer header, refresh-once-on-401
    guards.ts            authGuard, guestGuard, onboardingGuard, roleGuard + role sets
    api.service.ts       every backend call
    errors.ts            backend error body -> readable message
  layout/shell.ts        toolbar + role-aware side navigation
  shared/page-state.ts   loading / error (with Retry) / empty states
  pages/                 one lazy-loaded component per screen
```

## 4. Authentication flow

### Email and password

1. `POST /api/auth/login` returns an access token and a refresh token.
2. `GET /api/users/me` loads the User Service profile (organization, roles).
   - **404** = logged in but no profile yet -> `/onboarding`.
3. The interceptor adds `Authorization: Bearer <token>` to every `/api` call
   except the public auth endpoints.

Registration calls `POST /api/auth/register` and then logs in. The password rules
(8+ characters, upper, lower, digit, one of `@$!%*?&`) are checked in the form too.

### Google

```text
"Continue with Google" -> /oauth2/authorization/google (-> Auth Service) -> Google
  -> Auth Service success handler creates/links the user, issues our JWTs,
     drops its HTTP session, and redirects to
     http://localhost:4200/auth/callback#accessToken=...&refreshToken=...
  -> AuthCallback reads the fragment, removes it from the address bar (history.replaceState),
     stores the tokens and continues like a normal login.
```

Tokens go in the URL **fragment**, which browsers never send to a server, so they don't
land in access logs or `Referer` headers. A failed or cancelled Google login redirects to
`/login?error=oauth`. The frontend address is `app.frontend-url` (`FRONTEND_URL`) in Auth Service.

### Expired access token

On a 401 the interceptor calls `POST /api/auth/refresh` **once** (parallel requests share
the same refresh), stores the new tokens and retries. If the refresh itself fails, the
session is cleared and the user lands on `/login?expired=1`. Errors of the retried request
(403, 500, …) are passed to the page and do **not** log the user out.

### Logout

`POST /api/auth/logout` revokes the refresh token (best effort), then local storage is cleared.

### Token storage trade-off

Tokens are in `localStorage` (keys `sf.accessToken`, `sf.refreshToken`). That is simple and
survives reloads, but any XSS could read them. Angular escapes template output by default and
the app uses no `innerHTML`, which keeps that risk low. The stronger option — refresh token in
an `HttpOnly` cookie set by the gateway — is a later hardening step.

## 5. Onboarding (user without an organization)

A new account has no User Service profile. The onboarding page offers:

- **Create an organization** (`POST /api/organizations`): the creator gets a profile linked to
  their Auth ID and the `ORG_ADMIN` role.
- **Join one**: copy your account (Auth) ID and give it to an org admin, who adds you on the
  Users page. "I've been added — continue" reloads the profile.

## 6. Role-based UI

The UI hides what you can't do; **the backend still checks every call**. Guards and menus only
prevent dead links and forbidden pages.

| Screen | Who sees it |
|---|---|
| Dashboard, Projects, Organization, Roles & permissions | everyone with a profile |
| Users | SUPER_ADMIN, ORG_ADMIN, MANAGER, VIEWER (`roleGuard` + menu) |
| Add user | ORG_ADMIN |
| Change roles | ORG_ADMIN, SUPER_ADMIN (not on yourself; only SUPER_ADMIN offers SUPER_ADMIN) |
| Edit organization | ORG_ADMIN of that org, SUPER_ADMIN |
| Audit log | SUPER_ADMIN, ORG_ADMIN |

Inside a project the controls follow the **project** role (same rules as `ProjectAuthorizationService`):

| | Owner | Project admin | Editor | Viewer / org admin without project role |
|---|---|---|---|---|
| Change status, create/assign/delete tasks | ✔ | ✔ | ✔ | read-only |
| Add/remove members, change member roles, delete project | ✔ | ✔ | – | – |

## 7. Pages

| Route | Page | Backend |
|---|---|---|
| `/login`, `/register` | reactive forms, Google button | Auth |
| `/auth/callback` | stores OAuth tokens | – |
| `/onboarding` | create org / show account ID | User |
| `/dashboard` | profile, project count, recent notifications | User, Project, Notification |
| `/projects` | search, status filter, paging, create | Project |
| `/projects/:id` | tasks (filters, paging, create, status, assign, delete), members | Project, User |
| `/users` | search, paging, add user, change roles | User |
| `/organizations` | view / edit | User |
| `/roles` | permission matrix | – |
| `/audit` | event-type filter, paging, payload view | Notification |

Every data view uses `app-page-state` for loading, error (with Retry) and empty states.
Search inputs are debounced (300 ms) and reset paging to the first page.

### Known limitation: Auth ID vs profile ID

Adding a project member and assigning a task take the person's **Auth ID**, while tasks and
members store **profile IDs**. The project page maps between them with the organization user
directory. Plain `MEMBER`s can't read that directory (403), so for them the page shows a text
field for the Auth ID and displays people as `User 1a2b3c4d`. A small "project people" endpoint
in Project Service (or the directory opened to members) would remove this.

## 8. Backend changes made for the frontend (Day 8)

- **Gateway**: routes `/api/organizations/**` (User) and `/api/tasks/**` (Project); CORS allows `PATCH`;
  rate limit configurable (`RATE_LIMIT_MAX_REQUESTS`, default 300/min — 20 was too low for a SPA).
- **Auth Service**: OAuth success redirects to the SPA with tokens in the fragment instead of
  returning JSON; failures redirect to `/login?error=oauth`. Failed login/refresh now answer
  **401** (duplicate email **409**) with a JSON body. Before, they were unhandled exceptions that
  fell through to `/error`, which `oauth2Login` turned into a **302 to the Google login page**;
  the browser followed it, hit CORS, and the UI could only say "cannot reach the server".
  `/api/**` now gets a plain 401 instead of a login redirect.
- **User Service**: `GET /api/users/me`; `UserResponse` includes `authUserId`; organization
  endpoints now check the caller (see user-service.md); creating an organization links the
  creator's profile to their Auth ID.
- **Notification Service**: JWT-secured `GET /api/notifications` and `GET /api/notifications/audit`.

## 9. Tests

`npm test` runs:

- `core/auth-flow.spec.ts` — login/profile/404 onboarding, wrong password, logout,
  Bearer header, shared refresh + retry, refresh failure → `/login?expired=1`,
  403 after refresh keeps the session, guards for every org role.
- `layout/shell.spec.ts` — navigation per role (MEMBER, VIEWER, MANAGER, ORG_ADMIN).
- `app.spec.ts` — the root component renders.
