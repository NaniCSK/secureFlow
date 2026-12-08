import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { vi } from 'vitest';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';
import { CAN_VIEW_AUDIT, CAN_VIEW_USERS, authGuard, guestGuard, onboardingGuard, roleGuard } from './guards';
import { OrgRole, UserProfile } from './models';

// A JWT the UI can decode (signature is never checked client-side).
function fakeJwt(sub: string, email: string): string {
  const b64 = (o: object) => btoa(JSON.stringify(o)).replace(/=+$/, '');
  return `${b64({ alg: 'HS256' })}.${b64({ sub, email })}.sig`;
}

function profile(roles: OrgRole[]): UserProfile {
  return {
    id: 'profile-1', authUserId: 'auth-1', name: 'Ada', email: 'ada@example.test',
    organizationId: 'org-1', organizationName: 'Labs', roles, active: true,
    createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
  };
}

function setup() {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  return {
    auth: TestBed.inject(AuthService),
    http: TestBed.inject(HttpClient),
    httpMock: TestBed.inject(HttpTestingController),
    router: TestBed.inject(Router),
  };
}

/** Logged-in session without any HTTP: tokens in storage before AuthService is created. */
function loggedIn(roles: OrgRole[] | 'none') {
  localStorage.setItem('sf.accessToken', fakeJwt('auth-1', 'ada@example.test'));
  localStorage.setItem('sf.refreshToken', 'refresh-1');
  const ctx = setup();
  if (roles === 'none') {
    ctx.auth.profileState.set('none');
  } else {
    ctx.auth.profile.set(profile(roles));
    ctx.auth.profileState.set('loaded');
  }
  return ctx;
}

beforeEach(() => localStorage.clear());
afterEach(() => TestBed.inject(HttpTestingController).verify());

describe('AuthService', () => {
  it('login stores both tokens and loads the profile', async () => {
    const { auth, httpMock } = setup();
    const done = auth.login('ada@example.test', 'Secret1!');

    httpMock.expectOne('/api/auth/login').flush({ accessToken: fakeJwt('auth-1', 'ada@example.test'), refreshToken: 'r1' });
    await Promise.resolve();
    httpMock.expectOne('/api/users/me').flush(profile(['MEMBER']));
    await done;

    expect(localStorage.getItem('sf.refreshToken')).toBe('r1');
    expect(auth.isLoggedIn()).toBe(true);
    expect(auth.claims()?.email).toBe('ada@example.test');
    expect(auth.profileState()).toBe('loaded');
    expect(auth.hasAnyRole('MEMBER')).toBe(true);
  });

  it('a user without a profile (404 on /users/me) is sent to onboarding', async () => {
    const { auth, httpMock } = setup();
    const done = auth.login('new@example.test', 'Secret1!');

    httpMock.expectOne('/api/auth/login').flush({ accessToken: fakeJwt('auth-2', 'new@example.test'), refreshToken: 'r2' });
    await Promise.resolve();
    httpMock.expectOne('/api/users/me').flush({ message: 'No user profile yet' }, { status: 404, statusText: 'Not Found' });
    await done;

    expect(auth.isLoggedIn()).toBe(true);
    expect(auth.profileState()).toBe('none');
  });

  it('wrong password leaves the user logged out', async () => {
    const { auth, httpMock } = setup();
    const done = auth.login('ada@example.test', 'nope');

    httpMock.expectOne('/api/auth/login').flush({ message: 'Invalid credentials' }, { status: 401, statusText: 'Unauthorized' });

    await expect(done).rejects.toBeTruthy();
    expect(auth.isLoggedIn()).toBe(false);
    expect(localStorage.getItem('sf.accessToken')).toBeNull();
  });

  it('logout revokes the refresh token, clears storage and goes to /login', async () => {
    const { auth, httpMock, router } = loggedIn(['MEMBER']);
    const nav = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    const done = auth.logout();
    const req = httpMock.expectOne('/api/auth/logout');
    expect(req.request.body).toEqual({ refreshToken: 'refresh-1' });
    expect(req.request.headers.has('Authorization')).toBe(false);   // public auth endpoint
    req.flush(null);
    await done;

    expect(auth.isLoggedIn()).toBe(false);
    expect(auth.profile()).toBeNull();
    expect(localStorage.getItem('sf.refreshToken')).toBeNull();
    expect(nav).toHaveBeenCalledWith('/login');
  });
});

describe('authInterceptor', () => {
  it('adds the bearer token to API calls but not to login', () => {
    const { http, httpMock } = loggedIn(['MEMBER']);

    http.get('/api/projects').subscribe();
    http.post('/api/auth/login', {}).subscribe();

    expect(httpMock.expectOne('/api/projects').request.headers.get('Authorization'))
      .toBe(`Bearer ${localStorage.getItem('sf.accessToken')}`);
    expect(httpMock.expectOne('/api/auth/login').request.headers.has('Authorization')).toBe(false);
  });

  it('on 401 refreshes once and retries both waiting requests with the new token', async () => {
    const { http, httpMock } = loggedIn(['MEMBER']);
    const a = firstValueFrom(http.get('/api/projects'));
    const b = firstValueFrom(http.get('/api/tasks'));

    httpMock.expectOne('/api/projects').flush(null, { status: 401, statusText: 'Unauthorized' });
    httpMock.expectOne('/api/tasks').flush(null, { status: 401, statusText: 'Unauthorized' });

    const refresh = httpMock.match('/api/auth/refresh');
    expect(refresh.length).toBe(1);                       // shared, not one per request
    refresh[0].flush({ accessToken: 'new-access', refreshToken: 'new-refresh' });

    const retryA = httpMock.expectOne('/api/projects');
    const retryB = httpMock.expectOne('/api/tasks');
    expect(retryA.request.headers.get('Authorization')).toBe('Bearer new-access');
    expect(retryB.request.headers.get('Authorization')).toBe('Bearer new-access');
    retryA.flush({ ok: 'a' });
    retryB.flush({ ok: 'b' });

    expect(await a).toEqual({ ok: 'a' });
    expect(await b).toEqual({ ok: 'b' });
    expect(localStorage.getItem('sf.refreshToken')).toBe('new-refresh');
  });

  it('a failed refresh ends the session and redirects to /login?expired=1', async () => {
    const { auth, http, httpMock, router } = loggedIn(['MEMBER']);
    const nav = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const call = firstValueFrom(http.get('/api/projects'));

    httpMock.expectOne('/api/projects').flush(null, { status: 401, statusText: 'Unauthorized' });
    httpMock.expectOne('/api/auth/refresh').flush(null, { status: 401, statusText: 'Unauthorized' });

    await expect(call).rejects.toBeTruthy();
    expect(auth.isLoggedIn()).toBe(false);
    expect(nav).toHaveBeenCalledWith(['/login'], { queryParams: { expired: 1 } });
  });

  it('a 403 after a successful refresh does not log the user out', async () => {
    const { auth, http, httpMock } = loggedIn(['MEMBER']);
    const call = firstValueFrom(http.get('/api/projects/x'));

    httpMock.expectOne('/api/projects/x').flush(null, { status: 401, statusText: 'Unauthorized' });
    httpMock.expectOne('/api/auth/refresh').flush({ accessToken: 'new-access', refreshToken: 'new-refresh' });
    httpMock.expectOne('/api/projects/x').flush(null, { status: 403, statusText: 'Forbidden' });

    await expect(call).rejects.toMatchObject({ status: 403 });
    expect(auth.isLoggedIn()).toBe(true);
  });

  it('403 is passed through without trying to refresh', async () => {
    const { http, httpMock } = loggedIn(['MEMBER']);
    const call = firstValueFrom(http.get('/api/notifications/audit'));

    httpMock.expectOne('/api/notifications/audit').flush(null, { status: 403, statusText: 'Forbidden' });

    await expect(call).rejects.toMatchObject({ status: 403 });
    httpMock.expectNone('/api/auth/refresh');
  });
});

describe('route guards', () => {
  const route = {} as ActivatedRouteSnapshot;
  const state = (url: string) => ({ url }) as RouterStateSnapshot;
  const run = (guard: () => unknown) => TestBed.runInInjectionContext(guard);
  const urlOf = (result: unknown) => (result instanceof UrlTree ? TestBed.inject(Router).serializeUrl(result) : result);

  it('authGuard sends logged-out users to login with a return URL', () => {
    setup();
    expect(urlOf(run(() => authGuard(route, state('/projects/42'))))).toBe('/login?returnUrl=%2Fprojects%2F42');
  });

  it('authGuard sends users without a profile to onboarding', () => {
    loggedIn('none');
    expect(urlOf(run(() => authGuard(route, state('/dashboard'))))).toBe('/onboarding');
  });

  it('authGuard lets users with a profile in', () => {
    loggedIn(['MEMBER']);
    expect(run(() => authGuard(route, state('/dashboard')))).toBe(true);
  });

  it('onboarding is only for logged-in users without a profile', () => {
    loggedIn(['MEMBER']);
    expect(urlOf(run(() => onboardingGuard(route, state('/onboarding'))))).toBe('/dashboard');
  });

  it('guestGuard keeps logged-in users away from the login page', () => {
    loggedIn(['MEMBER']);
    expect(urlOf(run(() => guestGuard(route, state('/login'))))).toBe('/dashboard');
  });

  const cases: [OrgRole, boolean, boolean][] = [
    // role,        users page, audit page
    ['SUPER_ADMIN', true, true],
    ['ORG_ADMIN', true, true],
    ['MANAGER', true, false],
    ['VIEWER', true, false],
    ['MEMBER', false, false],
  ];
  for (const [role, users, audit] of cases) {
    it(`roleGuard: ${role} ${users ? 'can' : 'cannot'} open Users, ${audit ? 'can' : 'cannot'} open Audit`, () => {
      loggedIn([role]);
      expect(urlOf(run(() => roleGuard(...CAN_VIEW_USERS)(route, state('/users'))))).toBe(users ? true : '/dashboard');
      expect(urlOf(run(() => roleGuard(...CAN_VIEW_AUDIT)(route, state('/audit'))))).toBe(audit ? true : '/dashboard');
    });
  }
});
