import { DatePipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';
import { AppNotification, Project } from '../core/models';
import { PageState } from '../shared/page-state';
import { label } from '../shared/format';

@Component({
  selector: 'app-dashboard',
  imports: [DatePipe, RouterLink, MatCardModule, MatChipsModule, MatIconModule, MatListModule, MatButtonModule, PageState],
  styles: `
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 16px; }
    .stat { font-size: 36px; font-weight: 500; }
  `,
  template: `
    <div class="page-header"><h1>Welcome, {{ auth.displayName() }}</h1></div>

    <div class="grid">
      <mat-card>
        <mat-card-header><mat-card-title>Your profile</mat-card-title></mat-card-header>
        <mat-card-content>
          @if (auth.profile(); as p) {
            <p>{{ p.email }}</p>
            <p class="muted">{{ p.organizationName }}</p>
            <mat-chip-set>
              @for (role of p.roles; track role) { <mat-chip>{{ label(role) }}</mat-chip> }
            </mat-chip-set>
          }
        </mat-card-content>
      </mat-card>

      <mat-card>
        <mat-card-header><mat-card-title>Projects</mat-card-title></mat-card-header>
        <mat-card-content>
          <app-page-state [loading]="projectsLoading()" [error]="projectsError()" [empty]="recent().length === 0"
                          emptyText="No projects yet" emptyIcon="folder_open" (retry)="loadProjects()">
            <div class="stat">{{ projectTotal() }}</div>
            <mat-nav-list dense>
              @for (p of recent(); track p.id) {
                <a mat-list-item [routerLink]="['/projects', p.id]">
                  <span matListItemTitle>{{ p.name }}</span>
                  <span matListItemLine>{{ label(p.status) }}</span>
                </a>
              }
            </mat-nav-list>
          </app-page-state>
        </mat-card-content>
        <mat-card-actions><a mat-button routerLink="/projects">All projects</a></mat-card-actions>
      </mat-card>

      <mat-card>
        <mat-card-header><mat-card-title>Recent notifications</mat-card-title></mat-card-header>
        <mat-card-content>
          <app-page-state [loading]="notesLoading()" [error]="notesError()" [empty]="notes().length === 0"
                          emptyText="Nothing new" emptyIcon="notifications_none" (retry)="loadNotifications()">
            <mat-list dense>
              @for (n of notes(); track n.id) {
                <mat-list-item>
                  <mat-icon matListItemIcon>notifications</mat-icon>
                  <span matListItemTitle>{{ n.message }}</span>
                  <span matListItemLine>{{ n.createdAt | date: 'medium' }}</span>
                </mat-list-item>
              }
            </mat-list>
          </app-page-state>
        </mat-card-content>
      </mat-card>
    </div>
  `,
})
export class Dashboard implements OnInit {
  protected readonly auth = inject(AuthService);
  private readonly api = inject(ApiService);
  protected readonly label = label;

  protected readonly projectsLoading = signal(true);
  protected readonly projectsError = signal<string | null>(null);
  protected readonly recent = signal<Project[]>([]);
  protected readonly projectTotal = signal(0);

  protected readonly notesLoading = signal(true);
  protected readonly notesError = signal<string | null>(null);
  protected readonly notes = signal<AppNotification[]>([]);

  ngOnInit(): void {
    // Independent: one failing service must not blank the whole dashboard.
    void this.loadProjects();
    void this.loadNotifications();
  }

  async loadProjects(): Promise<void> {
    const orgId = this.auth.profile()?.organizationId;
    if (!orgId) return;
    this.projectsLoading.set(true);
    this.projectsError.set(null);
    try {
      const page = await firstValueFrom(this.api.projects(orgId, { page: 0, size: 5 }));
      this.recent.set(page.content);
      this.projectTotal.set(page.totalElements);
    } catch (err) {
      this.projectsError.set(errorMessage(err));
    } finally {
      this.projectsLoading.set(false);
    }
  }

  async loadNotifications(): Promise<void> {
    this.notesLoading.set(true);
    this.notesError.set(null);
    try {
      this.notes.set((await firstValueFrom(this.api.notifications(0, 5))).content);
    } catch (err) {
      this.notesError.set(errorMessage(err));
    } finally {
      this.notesLoading.set(false);
    }
  }
}
