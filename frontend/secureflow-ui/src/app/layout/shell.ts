import { Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatMenuModule } from '@angular/material/menu';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { AuthService } from '../core/auth.service';
import { CAN_VIEW_AUDIT, CAN_VIEW_USERS } from '../core/guards';
import { OrgRole } from '../core/models';
import { label } from '../shared/format';

interface NavItem {
  path: string;
  icon: string;
  text: string;
  roles?: OrgRole[];   // missing = everyone with a profile
}

const NAV: NavItem[] = [
  { path: '/dashboard', icon: 'dashboard', text: 'Dashboard' },
  { path: '/projects', icon: 'folder', text: 'Projects' },
  { path: '/users', icon: 'group', text: 'Users', roles: CAN_VIEW_USERS },
  { path: '/organizations', icon: 'business', text: 'Organization' },
  { path: '/roles', icon: 'admin_panel_settings', text: 'Roles & permissions' },
  { path: '/audit', icon: 'history', text: 'Audit log', roles: CAN_VIEW_AUDIT },
];

/** The logged-in layout: toolbar, role-aware side navigation, and the routed page. */
@Component({
  selector: 'app-shell',
  imports: [
    RouterOutlet, RouterLink, RouterLinkActive,
    MatToolbarModule, MatSidenavModule, MatListModule, MatIconModule, MatButtonModule, MatMenuModule,
  ],
  template: `
    <mat-toolbar color="primary" class="toolbar">
      <mat-icon>shield</mat-icon>
      <span class="brand">SecureFlow</span>
      <span class="org">{{ auth.profile()?.organizationName }}</span>
      <span class="spacer"></span>
      <button mat-button [matMenuTriggerFor]="userMenu" aria-label="Account menu">
        <mat-icon>account_circle</mat-icon>
        {{ auth.displayName() }}
      </button>
      <mat-menu #userMenu="matMenu">
        <div class="menu-info">
          <div>{{ auth.profile()?.email }}</div>
          <small>{{ roleText() }}</small>
        </div>
        <button mat-menu-item (click)="auth.logout()">
          <mat-icon>logout</mat-icon> Log out
        </button>
      </mat-menu>
    </mat-toolbar>

    <mat-sidenav-container class="container">
      <mat-sidenav mode="side" opened class="sidenav">
        <mat-nav-list>
          @for (item of nav(); track item.path) {
            <a mat-list-item [routerLink]="item.path" routerLinkActive="active">
              <mat-icon matListItemIcon>{{ item.icon }}</mat-icon>
              <span matListItemTitle>{{ item.text }}</span>
            </a>
          }
        </mat-nav-list>
      </mat-sidenav>
      <mat-sidenav-content class="content">
        <router-outlet />
      </mat-sidenav-content>
    </mat-sidenav-container>
  `,
  styles: `
    .toolbar { position: sticky; top: 0; z-index: 2; gap: 8px; background: #005cbb; color: #fff; }
    .toolbar button { color: inherit; }
    .brand { font-weight: 600; }
    .org { opacity: .8; font-size: 14px; margin-left: 12px; }
    .spacer { flex: 1; }
    .container { height: calc(100vh - 64px); }
    .sidenav { width: 230px; }
    .content { padding: 24px; }
    .active { background: rgba(0, 0, 0, .06); }
    .menu-info { padding: 8px 16px; border-bottom: 1px solid #eee; }
  `,
})
export class Shell {
  protected readonly auth = inject(AuthService);

  // Navigation shows only what this user's roles can open (the API enforces it anyway).
  protected readonly nav = computed(() =>
    NAV.filter(item => !item.roles || this.auth.hasAnyRole(...item.roles)));

  protected readonly roleText = computed(() => this.auth.roles().map(label).join(', '));
}
