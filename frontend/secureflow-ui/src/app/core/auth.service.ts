import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, firstValueFrom, map, shareReplay, finalize, tap } from 'rxjs';
import { API } from './config';
import { LoginResponse, OrgRole, UserProfile } from './models';

const ACCESS_KEY = 'sf.accessToken';
const REFRESH_KEY = 'sf.refreshToken';

interface JwtClaims {
  sub: string;
  email?: string;
  exp?: number;
}

/**
 * Holds the session: tokens (localStorage), the decoded JWT and the caller's User Service profile.
 *
 * Profile states:
 *  - 'unknown' : not loaded yet
 *  - 'loaded'  : the user has a profile (organization, roles)
 *  - 'none'    : logged in but no profile yet -> onboarding (create an organization or ask an admin)
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  private readonly accessToken = signal<string | null>(localStorage.getItem(ACCESS_KEY));
  readonly profile = signal<UserProfile | null>(null);
  readonly profileState = signal<'unknown' | 'loaded' | 'none'>('unknown');

  readonly claims = computed(() => decode(this.accessToken()));
  readonly isLoggedIn = computed(() => this.accessToken() !== null);
  readonly roles = computed(() => this.profile()?.roles ?? []);
  readonly displayName = computed(() => this.profile()?.name ?? this.claims()?.email ?? '');

  // One refresh at a time: parallel 401s all wait for the same request.
  private refreshInFlight: Observable<string> | null = null;

  /** Runs once at startup: restore the profile if we still have tokens. */
  async init(): Promise<void> {
    if (this.isLoggedIn()) {
      await this.loadProfile();
    }
  }

  getAccessToken(): string | null {
    return this.accessToken();
  }

  hasAnyRole(...roles: OrgRole[]): boolean {
    const mine = this.roles();
    return roles.some(r => mine.includes(r));
  }

  async login(email: string, password: string): Promise<void> {
    const res = await firstValueFrom(
      this.http.post<LoginResponse>(`${API}/auth/login`, { email, password }));
    this.storeTokens(res.accessToken, res.refreshToken);
    await this.loadProfile();
  }

  async register(email: string, password: string): Promise<void> {
    await firstValueFrom(this.http.post(`${API}/auth/register`, { email, password }));
    await this.login(email, password);
  }

  /** Google / Keycloak: Auth Service redirected back with tokens in the URL fragment. */
  async completeOAuthLogin(accessToken: string, refreshToken: string): Promise<void> {
    this.storeTokens(accessToken, refreshToken);
    await this.loadProfile();
  }

  /** GET /api/users/me. 404 means "logged in, but no profile/organization yet". */
  async loadProfile(): Promise<void> {
    try {
      const me = await firstValueFrom(this.http.get<UserProfile>(`${API}/users/me`));
      this.profile.set(me);
      this.profileState.set('loaded');
    } catch (err) {
      this.profile.set(null);
      if (err instanceof HttpErrorResponse && err.status === 404) {
        this.profileState.set('none');
      } else if (err instanceof HttpErrorResponse && err.status === 401) {
        this.clear();
      } else {
        this.profileState.set('unknown');
        throw err;
      }
    }
  }

  /** Exchanges the refresh token for a new access token (used by the interceptor on 401). */
  refresh(): Observable<string> {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    if (!refreshToken) {
      throw new Error('No refresh token');
    }
    if (!this.refreshInFlight) {
      this.refreshInFlight = this.http
        .post<LoginResponse>(`${API}/auth/refresh`, { refreshToken })
        .pipe(
          tap(res => this.storeTokens(res.accessToken, res.refreshToken ?? refreshToken)),
          map(res => res.accessToken),
          finalize(() => (this.refreshInFlight = null)),
          shareReplay(1),
        );
    }
    return this.refreshInFlight;
  }

  hasRefreshToken(): boolean {
    return localStorage.getItem(REFRESH_KEY) !== null;
  }

  /** Revokes the refresh token on the server (best effort) and clears the session. */
  async logout(): Promise<void> {
    const refreshToken = localStorage.getItem(REFRESH_KEY);
    if (refreshToken) {
      try {
        await firstValueFrom(this.http.post(`${API}/auth/logout`, { refreshToken }));
      } catch {
        // Already expired or server down: clearing locally is enough to log out here.
      }
    }
    this.clear();
    await this.router.navigateByUrl('/login');
  }

  /** Forget everything locally (no server call). */
  clear(): void {
    localStorage.removeItem(ACCESS_KEY);
    localStorage.removeItem(REFRESH_KEY);
    this.accessToken.set(null);
    this.profile.set(null);
    this.profileState.set('unknown');
  }

  private storeTokens(accessToken: string, refreshToken: string): void {
    localStorage.setItem(ACCESS_KEY, accessToken);
    localStorage.setItem(REFRESH_KEY, refreshToken);
    this.accessToken.set(accessToken);
  }
}

// Reads the JWT payload (no signature check: the backend verifies; the UI only displays it).
function decode(token: string | null): JwtClaims | null {
  if (!token) return null;
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    return JSON.parse(atob(payload)) as JwtClaims;
  } catch {
    return null;
  }
}
