// All API calls use relative /api/... URLs. In development the Angular dev server proxies them
// to the API Gateway (proxy.conf.json -> http://localhost:8090), so the browser only ever talks
// to one origin and every request passes the gateway's JWT check, rate limit and routing.
export const API = '/api';

// Google login is a full-page browser redirect (OAuth needs it), not an API call.
// Auth Service sends the browser back to /auth/callback with SecureFlow tokens.
export const GOOGLE_LOGIN_URL = 'http://localhost:8081/oauth2/authorization/google';
