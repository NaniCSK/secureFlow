import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';
import { OrgRole } from './models';

// The guards only improve the experience (no dead links, no forbidden pages).
// Real security is on the backend: every API call is checked there again.

/** Logged in AND has a profile. Logged in without a profile -> onboarding. */
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);

  if (!auth.isLoggedIn()) {
    return router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
  }
  if (auth.profileState() === 'none') {
    return router.createUrlTree(['/onboarding']);
  }
  return true;
};

/** Logged in but no profile yet (only then is onboarding useful). */
export const onboardingGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);

  if (!auth.isLoggedIn()) {
    return router.createUrlTree(['/login']);
  }
  return auth.profileState() === 'none' ? true : router.createUrlTree(['/dashboard']);
};

/** Login / register pages: already logged in -> straight to the app. */
export const guestGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.isLoggedIn() ? inject(Router).createUrlTree(['/dashboard']) : true;
};

/** Only for users with at least one of the given organization roles. */
export function roleGuard(...roles: OrgRole[]): CanActivateFn {
  return () => {
    const auth = inject(AuthService);
    return auth.hasAnyRole(...roles) ? true : inject(Router).createUrlTree(['/dashboard']);
  };
}

/** Which organization roles may see which screens (used by the guards and the navigation). */
export const CAN_VIEW_USERS: OrgRole[] = ['SUPER_ADMIN', 'ORG_ADMIN', 'MANAGER', 'VIEWER'];
export const CAN_MANAGE_USERS: OrgRole[] = ['SUPER_ADMIN', 'ORG_ADMIN'];
export const CAN_VIEW_AUDIT: OrgRole[] = ['SUPER_ADMIN', 'ORG_ADMIN'];
