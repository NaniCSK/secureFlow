// All API calls use relative /api/... URLs. In development the Angular dev server proxies them
// to the API Gateway (proxy.conf.json -> http://localhost:8090), so the browser only ever talks
// to one origin and every request passes the gateway's JWT check, rate limit and routing.
export const API = '/api';

// Google login is a full-page browser redirect (OAuth needs it), not an API call.
// It is relative too: nginx (Docker, production) or the dev-server proxy forwards /oauth2/** and
// /login/oauth2/** to Auth Service, so the same build works on localhost and on the real domain.
// Auth Service sends the browser back to /auth/callback with SecureFlow tokens.
export const GOOGLE_LOGIN_URL = '/oauth2/authorization/google';
