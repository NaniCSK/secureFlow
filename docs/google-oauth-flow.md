# Google OAuth2 / OIDC Authentication Flow

## Overview

SecureFlow supports Google authentication using Spring Security OAuth2 Client
and OpenID Connect (OIDC).

Google is used as the external Identity Provider (IdP). After Google
successfully authenticates the user, SecureFlow creates or links a local user
account and issues its own JWT access token and refresh token.

## Authentication Flow

```text
User
 |
 | Login with Google
 v
SecureFlow Auth Service
 |
 | /oauth2/authorization/google
 v
Google
 |
 | User authenticates
 v
Google
 |
 | Authorization Code
 v
SecureFlow
 |
 | Exchange authorization code
 v
Google
 |
 | OIDC identity information
 v
OAuth2AuthenticationSuccessHandler
 |
 | email, name, provider ID
 v
AuthService
 |
 | Find existing user or create new user
 v
SecureFlow User
 |
 | Generate application JWT
 v
Access Token + Refresh Token
 |
 | 302 -> {app.frontend-url}/auth/callback#accessToken=...&refreshToken=...
 v
Angular AuthCallback page
 |
 v
SecureFlow Protected APIs (through the API Gateway)
```

## Handing the tokens to the frontend

After issuing the JWTs, `OAuth2AuthenticationSuccessHandler`:

1. invalidates the temporary HTTP session used during the OAuth2 redirect dance
   (the app itself stays stateless and uses JWTs), and
2. redirects to `{app.frontend-url}/auth/callback#accessToken=...&refreshToken=...`
   (`app.frontend-url` = env `FRONTEND_URL`, default `http://localhost:4200`).

The tokens travel in the URL **fragment**, which the browser never sends to any server, so they
don't appear in server logs or `Referer` headers. The Angular callback page removes the fragment
from the address bar immediately.

If Google login fails or is cancelled, the failure handler in `SecurityConfig` redirects to
`{app.frontend-url}/login?error=oauth`.
