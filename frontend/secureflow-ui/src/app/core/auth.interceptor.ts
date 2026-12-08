import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { AuthService } from './auth.service';

// Endpoints that must not carry (or refresh) a token.
const PUBLIC_AUTH = ['/api/auth/login', '/api/auth/register', '/api/auth/refresh', '/api/auth/logout'];

/**
 * Adds "Authorization: Bearer <access token>" to every API call.
 * On 401 (expired access token) it refreshes once and retries the original request;
 * if the refresh fails too, the session is over and the user goes back to /login.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);

  if (PUBLIC_AUTH.some(path => req.url.startsWith(path))) {
    return next(req);
  }

  return next(withToken(req, auth.getAccessToken())).pipe(
    catchError((err: unknown) => {
      if (!(err instanceof HttpErrorResponse) || err.status !== 401 || !auth.hasRefreshToken()) {
        return throwError(() => err);
      }
      return auth.refresh().pipe(
        // Only a failed *refresh* ends the session; errors of the retried request pass through.
        catchError(refreshErr => {
          auth.clear();
          router.navigate(['/login'], { queryParams: { expired: 1 } });
          return throwError(() => refreshErr);
        }),
        switchMap(newToken => next(withToken(req, newToken))),
      );
    }),
  );
};

function withToken(req: HttpRequest<unknown>, token: string | null): HttpRequest<unknown> {
  return token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;
}
