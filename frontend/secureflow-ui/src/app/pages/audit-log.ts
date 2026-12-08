import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { ApiService } from '../core/api.service';
import { errorMessage } from '../core/errors';
import { AuditEvent } from '../core/models';
import { PageState } from '../shared/page-state';
import { shortId } from '../shared/format';

// Event types Notification Service records (see docs/event-driven-architecture.md).
const EVENT_TYPES = ['ProjectCreated', 'TaskAssigned', 'UserInvited', 'RoleChanged'];

/** Every consumed Kafka event, newest first. ORG_ADMIN sees their organization, SUPER_ADMIN all. */
@Component({
  selector: 'app-audit-log',
  imports: [DatePipe, ReactiveFormsModule, MatTableModule, MatPaginatorModule, MatFormFieldModule, MatSelectModule, MatButtonModule, MatIconModule, MatCardModule, PageState],
  styles: `
    pre { white-space: pre-wrap; word-break: break-all; background: #f5f5f5; padding: 8px; margin: 0 0 8px; font-size: 12px; }
  `,
  template: `
    <div class="page-header"><h1>Audit log</h1></div>

    <div class="filters">
      <mat-form-field appearance="outline">
        <mat-label>Event type</mat-label>
        <mat-select [formControl]="eventType">
          <mat-option [value]="null">All</mat-option>
          @for (t of eventTypes; track t) { <mat-option [value]="t">{{ t }}</mat-option> }
        </mat-select>
      </mat-form-field>
      <button mat-stroked-button (click)="load()"><mat-icon>refresh</mat-icon> Refresh</button>
    </div>

    <mat-card class="table-card">
      <app-page-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0"
                      emptyText="No events recorded" emptyIcon="history" (retry)="load()">
        <table mat-table [dataSource]="rows()" multiTemplateDataRows>
          <ng-container matColumnDef="occurredAt">
            <th mat-header-cell *matHeaderCellDef>When</th>
            <td mat-cell *matCellDef="let e">{{ (e.occurredAt ?? e.receivedAt) | date: 'medium' }}</td>
          </ng-container>
          <ng-container matColumnDef="eventType">
            <th mat-header-cell *matHeaderCellDef>Event</th>
            <td mat-cell *matCellDef="let e"><span class="badge">{{ e.eventType }}</span> <span class="muted">v{{ e.eventVersion }}</span></td>
          </ng-container>
          <ng-container matColumnDef="actor">
            <th mat-header-cell *matHeaderCellDef>Actor</th>
            <td mat-cell *matCellDef="let e"><span class="mono" [title]="e.actorUserId ?? ''">{{ shortId(e.actorUserId) || '—' }}</span></td>
          </ng-container>
          <ng-container matColumnDef="topic">
            <th mat-header-cell *matHeaderCellDef>Topic</th>
            <td mat-cell *matCellDef="let e" class="mono">{{ e.sourceTopic }}</td>
          </ng-container>
          <ng-container matColumnDef="expand">
            <th mat-header-cell *matHeaderCellDef></th>
            <td mat-cell *matCellDef="let e">
              <button mat-icon-button (click)="toggle(e)" [attr.aria-label]="expanded() === e.eventId ? 'Hide payload' : 'Show payload'">
                <mat-icon>{{ expanded() === e.eventId ? 'expand_less' : 'expand_more' }}</mat-icon>
              </button>
            </td>
          </ng-container>
          <ng-container matColumnDef="detail">
            <td mat-cell *matCellDef="let e" [attr.colspan]="columns.length">
              @if (expanded() === e.eventId) {
                <div class="muted mono">event {{ e.eventId }}</div>
                <pre>{{ pretty(e.payload) }}</pre>
              }
            </td>
          </ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let e; columns: columns"></tr>
          <tr mat-row *matRowDef="let e; columns: ['detail']" [style.display]="expanded() === e.eventId ? '' : 'none'"></tr>
        </table>
      </app-page-state>
      <mat-paginator [length]="total()" [pageIndex]="pageIndex()" [pageSize]="pageSize()"
                     [pageSizeOptions]="[10, 25, 50, 100]" (page)="onPage($event)" />
    </mat-card>
  `,
})
export class AuditLog implements OnInit {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly shortId = shortId;
  protected readonly eventTypes = EVENT_TYPES;
  protected readonly columns = ['occurredAt', 'eventType', 'actor', 'topic', 'expand'];

  protected readonly eventType = new FormControl<string | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly rows = signal<AuditEvent[]>([]);
  protected readonly total = signal(0);
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(25);
  protected readonly expanded = signal<string | null>(null);

  ngOnInit(): void {
    this.eventType.valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => { this.pageIndex.set(0); void this.load(); });
    void this.load();
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const page = await firstValueFrom(this.api.auditEvents({
        page: this.pageIndex(), size: this.pageSize(), eventType: this.eventType.value,
      }));
      this.rows.set(page.content);
      this.total.set(page.totalElements);
    } catch (err) {
      this.error.set(errorMessage(err));
    } finally {
      this.loading.set(false);
    }
  }

  onPage(e: PageEvent): void {
    this.pageIndex.set(e.pageIndex);
    this.pageSize.set(e.pageSize);
    void this.load();
  }

  toggle(e: AuditEvent): void {
    this.expanded.set(this.expanded() === e.eventId ? null : e.eventId);
  }

  protected pretty(payload: string | null): string {
    if (!payload) return '(no payload)';
    try {
      return JSON.stringify(JSON.parse(payload), null, 2);
    } catch {
      return payload;
    }
  }
}
