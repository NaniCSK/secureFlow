import { Routes } from '@angular/router';
import { CAN_VIEW_AUDIT, CAN_VIEW_USERS, authGuard, guestGuard, onboardingGuard, roleGuard } from './core/guards';
import { Shell } from './layout/shell';

export const routes: Routes = [
  // Public pages
  { path: 'login', canActivate: [guestGuard], loadComponent: () => import('./pages/login').then(m => m.Login) },
  { path: 'register', canActivate: [guestGuard], loadComponent: () => import('./pages/register').then(m => m.Register) },
  { path: 'auth/callback', loadComponent: () => import('./pages/auth-callback').then(m => m.AuthCallback) },

  // Logged in, no organization yet
  { path: 'onboarding', canActivate: [onboardingGuard], loadComponent: () => import('./pages/onboarding').then(m => m.Onboarding) },

  // The app
  {
    path: '',
    component: Shell,
    canActivate: [authGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      { path: 'dashboard', loadComponent: () => import('./pages/dashboard').then(m => m.Dashboard) },
      { path: 'projects', loadComponent: () => import('./pages/projects').then(m => m.Projects) },
      { path: 'projects/:id', loadComponent: () => import('./pages/project-detail').then(m => m.ProjectDetail) },
      { path: 'users', canActivate: [roleGuard(...CAN_VIEW_USERS)], loadComponent: () => import('./pages/users').then(m => m.Users) },
      { path: 'organizations', loadComponent: () => import('./pages/organizations').then(m => m.Organizations) },
      { path: 'roles', loadComponent: () => import('./pages/roles').then(m => m.Roles) },
      { path: 'audit', canActivate: [roleGuard(...CAN_VIEW_AUDIT)], loadComponent: () => import('./pages/audit-log').then(m => m.AuditLog) },
    ],
  },
  { path: '**', redirectTo: '' },
];
