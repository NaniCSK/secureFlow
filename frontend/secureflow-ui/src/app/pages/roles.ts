import { Component, computed, inject } from '@angular/core';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { AuthService } from '../core/auth.service';
import { OrgRole } from '../core/models';
import { label } from '../shared/format';

interface Rule {
  action: string;
  allowed: OrgRole[];
}

// Mirrors the checks in User Service, Project Service and Notification Service.
// The backend is the source of truth; this page explains it.
const ORG_RULES: Rule[] = [
  { action: 'See own organization', allowed: ['SUPER_ADMIN', 'ORG_ADMIN', 'MANAGER', 'MEMBER', 'VIEWER'] },
  { action: 'See all organizations', allowed: ['SUPER_ADMIN'] },
  { action: 'Edit organization', allowed: ['SUPER_ADMIN', 'ORG_ADMIN'] },
  { action: 'Delete organization', allowed: ['SUPER_ADMIN'] },
  { action: 'List organization users', allowed: ['SUPER_ADMIN', 'ORG_ADMIN', 'MANAGER', 'VIEWER'] },
  { action: 'Add users to the organization', allowed: ['ORG_ADMIN'] },
  { action: 'Change user roles', allowed: ['SUPER_ADMIN', 'ORG_ADMIN'] },
  { action: 'Grant SUPER_ADMIN', allowed: ['SUPER_ADMIN'] },
  { action: 'Create projects', allowed: ['SUPER_ADMIN', 'ORG_ADMIN', 'MANAGER', 'MEMBER', 'VIEWER'] },
  { action: 'View every project in the organization', allowed: ['SUPER_ADMIN', 'ORG_ADMIN'] },
  { action: 'Read the audit log', allowed: ['SUPER_ADMIN', 'ORG_ADMIN'] },
];

const PROJECT_RULES: { action: string; owner: boolean; admin: boolean; editor: boolean; viewer: boolean }[] = [
  { action: 'View project, tasks and members', owner: true, admin: true, editor: true, viewer: true },
  { action: 'Change project status / details', owner: true, admin: true, editor: true, viewer: false },
  { action: 'Create, update, assign and delete tasks', owner: true, admin: true, editor: true, viewer: false },
  { action: 'Add / remove members, change member roles', owner: true, admin: true, editor: false, viewer: false },
  { action: 'Delete the project', owner: true, admin: true, editor: false, viewer: false },
  { action: 'Leave the project', owner: false, admin: true, editor: true, viewer: true },
];

@Component({
  selector: 'app-roles',
  imports: [MatCardModule, MatIconModule],
  styles: `
    table { border-collapse: collapse; width: 100%; }
    th, td { padding: 8px 12px; border-bottom: 1px solid #e0e0e0; text-align: center; }
    th:first-child, td:first-child { text-align: left; }
    th.mine { background: #e8eaf6; }
    mat-card { margin-bottom: 24px; overflow-x: auto; }
    .yes { color: #2e7d32; } .no { color: #bbb; }
  `,
  template: `
    <div class="page-header"><h1>Roles &amp; permissions</h1></div>
    <p class="muted">Your organization roles: {{ myRolesText() }}. Columns you hold are highlighted.</p>

    <mat-card>
      <mat-card-content>
        <h2>Organization roles</h2>
        <table>
          <thead>
            <tr>
              <th>Action</th>
              @for (r of orgRoles; track r) { <th [class.mine]="auth.hasAnyRole(r)">{{ label(r) }}</th> }
            </tr>
          </thead>
          <tbody>
            @for (rule of orgRules; track rule.action) {
              <tr>
                <td>{{ rule.action }}</td>
                @for (r of orgRoles; track r) {
                  <td>
                    @if (rule.allowed.includes(r)) { <mat-icon class="yes" aria-label="allowed">check</mat-icon> }
                    @else { <mat-icon class="no" aria-label="not allowed">remove</mat-icon> }
                  </td>
                }
              </tr>
            }
          </tbody>
        </table>
      </mat-card-content>
    </mat-card>

    <mat-card>
      <mat-card-content>
        <h2>Project roles</h2>
        <p class="muted">Given per project. The creator is the owner. Organization admins can view every project but need a project role to change it.</p>
        <table>
          <thead><tr><th>Action</th><th>Owner</th><th>Project admin</th><th>Editor</th><th>Viewer</th></tr></thead>
          <tbody>
            @for (rule of projectRules; track rule.action) {
              <tr>
                <td>{{ rule.action }}</td>
                @for (ok of [rule.owner, rule.admin, rule.editor, rule.viewer]; track $index) {
                  <td>
                    @if (ok) { <mat-icon class="yes" aria-label="allowed">check</mat-icon> }
                    @else { <mat-icon class="no" aria-label="not allowed">remove</mat-icon> }
                  </td>
                }
              </tr>
            }
          </tbody>
        </table>
      </mat-card-content>
    </mat-card>
  `,
})
export class Roles {
  protected readonly auth = inject(AuthService);
  protected readonly label = label;
  protected readonly orgRoles: OrgRole[] = ['SUPER_ADMIN', 'ORG_ADMIN', 'MANAGER', 'MEMBER', 'VIEWER'];
  protected readonly orgRules = ORG_RULES;
  protected readonly projectRules = PROJECT_RULES;
  protected readonly myRolesText = computed(() => this.auth.roles().map(label).join(', ') || 'none');
}
