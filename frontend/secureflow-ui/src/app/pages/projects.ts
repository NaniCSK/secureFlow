import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { debounceTime, distinctUntilChanged, firstValueFrom } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';
import { PROJECT_STATUSES, Project, ProjectStatus } from '../core/models';
import { PageState } from '../shared/page-state';
import { label, toInstant } from '../shared/format';

function dueAfterStart(group: import('@angular/forms').AbstractControl) {
  const start = group.get('startDate')?.value as Date | null;
  const due = group.get('dueDate')?.value as Date | null;
  return start && due && due < start ? { dueBeforeStart: true } : null;
}

@Component({
  selector: 'app-projects',
  imports: [
    DatePipe, ReactiveFormsModule, MatTableModule, MatPaginatorModule, MatFormFieldModule, MatInputModule,
    MatSelectModule, MatButtonModule, MatIconModule, MatCardModule, MatDatepickerModule, PageState,
  ],
  template: `
    <div class="page-header">
      <h1>Projects</h1>
      <button mat-flat-button color="primary" (click)="showCreate.set(!showCreate())">
        <mat-icon>{{ showCreate() ? 'close' : 'add' }}</mat-icon> {{ showCreate() ? 'Cancel' : 'New project' }}
      </button>
    </div>

    @if (showCreate()) {
      <mat-card style="margin-bottom:16px">
        <mat-card-content>
          @if (createError()) { <p class="form-error" role="alert">{{ createError() }}</p> }
          <form [formGroup]="form" (ngSubmit)="create()" class="form-grid">
            <mat-form-field appearance="outline">
              <mat-label>Name</mat-label>
              <input matInput formControlName="name" />
              @if (form.controls.name.hasError('required')) { <mat-error>Name is required</mat-error> }
              @if (form.controls.name.hasError('maxlength')) { <mat-error>At most 150 characters</mat-error> }
            </mat-form-field>
            <mat-form-field appearance="outline">
              <mat-label>Description</mat-label>
              <textarea matInput formControlName="description" rows="2"></textarea>
              @if (form.controls.description.hasError('maxlength')) { <mat-error>At most 2000 characters</mat-error> }
            </mat-form-field>
            <div class="row">
              <mat-form-field appearance="outline">
                <mat-label>Start date</mat-label>
                <input matInput [matDatepicker]="start" formControlName="startDate" />
                <mat-datepicker-toggle matIconSuffix [for]="start" />
                <mat-datepicker #start />
              </mat-form-field>
              <mat-form-field appearance="outline">
                <mat-label>Due date</mat-label>
                <input matInput [matDatepicker]="due" formControlName="dueDate" />
                <mat-datepicker-toggle matIconSuffix [for]="due" />
                <mat-datepicker #due />
              </mat-form-field>
            </div>
            @if (form.hasError('dueBeforeStart')) { <p class="form-error">Due date must be after the start date</p> }
            <div><button mat-flat-button color="primary" type="submit" [disabled]="saving()">Create project</button></div>
          </form>
        </mat-card-content>
      </mat-card>
    }

    <div class="filters">
      <mat-form-field appearance="outline">
        <mat-label>Search</mat-label>
        <input matInput [formControl]="search" placeholder="Name or description" />
        <mat-icon matSuffix>search</mat-icon>
      </mat-form-field>
      <mat-form-field appearance="outline">
        <mat-label>Status</mat-label>
        <mat-select [formControl]="status">
          <mat-option [value]="null">All</mat-option>
          @for (s of statuses; track s) { <mat-option [value]="s">{{ label(s) }}</mat-option> }
        </mat-select>
      </mat-form-field>
    </div>

    <mat-card class="table-card">
      <app-page-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0"
                      emptyText="No projects match" emptyIcon="folder_open" (retry)="load()">
        <table mat-table [dataSource]="rows()">
          <ng-container matColumnDef="name">
            <th mat-header-cell *matHeaderCellDef>Name</th>
            <td mat-cell *matCellDef="let p">{{ p.name }}</td>
          </ng-container>
          <ng-container matColumnDef="status">
            <th mat-header-cell *matHeaderCellDef>Status</th>
            <td mat-cell *matCellDef="let p"><span class="badge">{{ label(p.status) }}</span></td>
          </ng-container>
          <ng-container matColumnDef="dueDate">
            <th mat-header-cell *matHeaderCellDef>Due</th>
            <td mat-cell *matCellDef="let p">{{ p.dueDate | date: 'mediumDate' }}</td>
          </ng-container>
          <ng-container matColumnDef="createdAt">
            <th mat-header-cell *matHeaderCellDef>Created</th>
            <td mat-cell *matCellDef="let p">{{ p.createdAt | date: 'mediumDate' }}</td>
          </ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let p; columns: columns" (click)="open(p)" style="cursor:pointer"></tr>
        </table>
      </app-page-state>
      <mat-paginator [length]="total()" [pageIndex]="pageIndex()" [pageSize]="pageSize()"
                     [pageSizeOptions]="[5, 10, 25, 50]" (page)="onPage($event)" />
    </mat-card>
  `,
})
export class Projects implements OnInit {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly label = label;
  protected readonly statuses = PROJECT_STATUSES;
  protected readonly columns = ['name', 'status', 'dueDate', 'createdAt'];

  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly status = new FormControl<ProjectStatus | null>(null);

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly rows = signal<Project[]>([]);
  protected readonly total = signal(0);
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(10);

  protected readonly showCreate = signal(false);
  protected readonly saving = signal(false);
  protected readonly createError = signal<string | null>(null);
  protected readonly form = inject(FormBuilder).group({
    name: ['', [Validators.required, Validators.maxLength(150)]],
    description: ['', Validators.maxLength(2000)],
    startDate: [null as Date | null],
    dueDate: [null as Date | null],
  }, { validators: dueAfterStart });

  ngOnInit(): void {
    // New filter -> back to the first page.
    this.search.valueChanges.pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => { this.pageIndex.set(0); void this.load(); });
    this.status.valueChanges.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => { this.pageIndex.set(0); void this.load(); });
    void this.load();
  }

  async load(): Promise<void> {
    const orgId = this.auth.profile()?.organizationId;
    if (!orgId) return;
    this.loading.set(true);
    this.error.set(null);
    try {
      const page = await firstValueFrom(this.api.projects(orgId, {
        page: this.pageIndex(), size: this.pageSize(), search: this.search.value.trim(), status: this.status.value,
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

  open(p: Project): void {
    void this.router.navigate(['/projects', p.id]);
  }

  async create(): Promise<void> {
    const orgId = this.auth.profile()?.organizationId;
    if (this.form.invalid || !orgId) {
      this.form.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    this.createError.set(null);
    try {
      const v = this.form.getRawValue();
      const created = await firstValueFrom(this.api.createProject({
        name: v.name!.trim(), description: v.description || null, organizationId: orgId,
        startDate: toInstant(v.startDate), dueDate: toInstant(v.dueDate),
      }));
      this.form.reset();
      this.showCreate.set(false);
      await this.router.navigate(['/projects', created.id]);
    } catch (err) {
      this.createError.set(errorMessage(err));
    } finally {
      this.saving.set(false);
    }
  }
}
