import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { debounceTime, distinctUntilChanged, firstValueFrom } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { MatTableModule } from '@angular/material/table';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';
import { ORG_ROLES, OrgRole, UserProfile } from '../core/models';
import { PageState } from '../shared/page-state';
import { label } from '../shared/format';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Organization users. Visible to ORG_ADMIN, MANAGER, VIEWER (and SUPER_ADMIN).
 * Only ORG_ADMIN adds people; ORG_ADMIN and SUPER_ADMIN change roles.
 */
@Component({
  selector: 'app-users',
  imports: [
    ReactiveFormsModule, MatTableModule, MatPaginatorModule, MatFormFieldModule, MatInputModule, MatSelectModule,
    MatButtonModule, MatIconModule, MatCardModule, MatChipsModule, MatSnackBarModule, PageState,
  ],
  styles: `.card-gap { margin-bottom: 16px; }`,
  template: `
    <div class="page-header">
      <h1>Users</h1>
      @if (canCreate()) {
        <button mat-flat-button color="primary" (click)="showCreate.set(!showCreate())">
          <mat-icon>{{ showCreate() ? 'close' : 'person_add' }}</mat-icon> {{ showCreate() ? 'Cancel' : 'Add user' }}
        </button>
      }
    </div>

    @if (showCreate()) {
      <mat-card class="card-gap">
        <mat-card-content>
          <p class="muted">The person registers first, then sends you the account ID shown on their welcome page.</p>
          @if (createError()) { <p class="form-error" role="alert">{{ createError() }}</p> }
          <form [formGroup]="createForm" (ngSubmit)="create()" class="row">
            <mat-form-field appearance="outline">
              <mat-label>Name</mat-label>
              <input matInput formControlName="name" />
              @if (createForm.controls.name.hasError('required')) { <mat-error>Name is required</mat-error> }
            </mat-form-field>
            <mat-form-field appearance="outline">
              <mat-label>Email</mat-label>
              <input matInput formControlName="email" type="email" />
              @if (createForm.controls.email.hasError('required')) { <mat-error>Email is required</mat-error> }
              @if (createForm.controls.email.hasError('email')) { <mat-error>Enter a valid email</mat-error> }
            </mat-form-field>
            <mat-form-field appearance="outline">
              <mat-label>Account (Auth) ID</mat-label>
              <input matInput formControlName="authUserId" />
              @if (createForm.controls.authUserId.hasError('required')) { <mat-error>Required</mat-error> }
              @if (createForm.controls.authUserId.hasError('pattern')) { <mat-error>Not a valid ID</mat-error> }
            </mat-form-field>
            <div style="flex:0"><button mat-flat-button color="primary" type="submit" [disabled]="saving()">Add</button></div>
          </form>
        </mat-card-content>
      </mat-card>
    }

    @if (editing(); as u) {
      <mat-card class="card-gap">
        <mat-card-content>
          <h3>Roles for {{ u.name }}</h3>
          <div class="row">
            <mat-form-field appearance="outline">
              <mat-label>Roles</mat-label>
              <mat-select [formControl]="rolesControl" multiple>
                @for (r of grantableRoles(); track r) { <mat-option [value]="r">{{ label(r) }}</mat-option> }
              </mat-select>
              @if (rolesControl.hasError('required')) { <mat-error>Pick at least one role</mat-error> }
            </mat-form-field>
            <div style="flex:0; display:flex; gap:8px">
              <button mat-flat-button color="primary" (click)="saveRoles(u)" [disabled]="saving()">Save</button>
              <button mat-button (click)="editing.set(null)">Cancel</button>
            </div>
          </div>
        </mat-card-content>
      </mat-card>
    }

    <div class="filters">
      <mat-form-field appearance="outline">
        <mat-label>Search</mat-label>
        <input matInput [formControl]="search" placeholder="Name or email" />
        <mat-icon matSuffix>search</mat-icon>
      </mat-form-field>
    </div>

    <mat-card class="table-card">
      <app-page-state [loading]="loading()" [error]="error()" [empty]="rows().length === 0"
                      emptyText="No users match" emptyIcon="group" (retry)="load()">
        <table mat-table [dataSource]="rows()">
          <ng-container matColumnDef="name">
            <th mat-header-cell *matHeaderCellDef>Name</th>
            <td mat-cell *matCellDef="let u">{{ u.name }}</td>
          </ng-container>
          <ng-container matColumnDef="email">
            <th mat-header-cell *matHeaderCellDef>Email</th>
            <td mat-cell *matCellDef="let u">{{ u.email }}</td>
          </ng-container>
          <ng-container matColumnDef="roles">
            <th mat-header-cell *matHeaderCellDef>Roles</th>
            <td mat-cell *matCellDef="let u">
              <mat-chip-set>@for (r of u.roles; track r) { <mat-chip>{{ label(r) }}</mat-chip> }</mat-chip-set>
            </td>
          </ng-container>
          <ng-container matColumnDef="active">
            <th mat-header-cell *matHeaderCellDef>Status</th>
            <td mat-cell *matCellDef="let u">
              <span class="badge" [class.ok]="u.active" [class.bad]="!u.active">{{ u.active ? 'Active' : 'Inactive' }}</span>
            </td>
          </ng-container>
          <ng-container matColumnDef="actions">
            <th mat-header-cell *matHeaderCellDef></th>
            <td mat-cell *matCellDef="let u">
              @if (canChangeRoles() && u.id !== myId()) {
                <button mat-icon-button (click)="startEdit(u)" aria-label="Change roles"><mat-icon>manage_accounts</mat-icon></button>
              }
            </td>
          </ng-container>
          <tr mat-header-row *matHeaderRowDef="columns"></tr>
          <tr mat-row *matRowDef="let u; columns: columns"></tr>
        </table>
      </app-page-state>
      <mat-paginator [length]="total()" [pageIndex]="pageIndex()" [pageSize]="pageSize()"
                     [pageSizeOptions]="[5, 10, 25, 50]" (page)="onPage($event)" />
    </mat-card>
  `,
})
export class Users implements OnInit {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly snack = inject(MatSnackBar);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly label = label;
  protected readonly columns = ['name', 'email', 'roles', 'active', 'actions'];

  protected readonly myId = computed(() => this.auth.profile()?.id);
  protected readonly canCreate = computed(() => this.auth.hasAnyRole('ORG_ADMIN'));
  protected readonly canChangeRoles = computed(() => this.auth.hasAnyRole('ORG_ADMIN', 'SUPER_ADMIN'));
  /** Only a SUPER_ADMIN may grant SUPER_ADMIN. */
  protected readonly grantableRoles = computed(() =>
    this.auth.hasAnyRole('SUPER_ADMIN') ? ORG_ROLES : ORG_ROLES.filter(r => r !== 'SUPER_ADMIN'));

  protected readonly search = new FormControl('', { nonNullable: true });
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly rows = signal<UserProfile[]>([]);
  protected readonly total = signal(0);
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(10);
  protected readonly saving = signal(false);

  protected readonly showCreate = signal(false);
  protected readonly createError = signal<string | null>(null);
  protected readonly createForm = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(150)]],
    email: ['', [Validators.required, Validators.email]],
    authUserId: ['', [Validators.required, Validators.pattern(UUID_PATTERN)]],
  });

  protected readonly editing = signal<UserProfile | null>(null);
  protected readonly rolesControl = new FormControl<OrgRole[]>([], { nonNullable: true, validators: Validators.required });

  private get orgId(): string {
    return this.auth.profile()?.organizationId ?? '';
  }

  ngOnInit(): void {
    this.search.valueChanges.pipe(debounceTime(300), distinctUntilChanged(), takeUntilDestroyed(this.destroyRef))
      .subscribe(() => { this.pageIndex.set(0); void this.load(); });
    void this.load();
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const page = await firstValueFrom(this.api.organizationUsers(this.orgId, {
        page: this.pageIndex(), size: this.pageSize(), search: this.search.value.trim(),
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

  async create(): Promise<void> {
    if (this.createForm.invalid) {
      this.createForm.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    this.createError.set(null);
    try {
      const v = this.createForm.getRawValue();
      const created = await firstValueFrom(this.api.createUser({
        name: v.name.trim(), email: v.email.trim(), authUserId: v.authUserId.trim(), organizationId: this.orgId,
      }));
      this.snack.open(`${created.name} added`, undefined, { duration: 2500 });
      this.createForm.reset();
      this.showCreate.set(false);
      await this.load();
    } catch (err) {
      this.createError.set(errorMessage(err));
    } finally {
      this.saving.set(false);
    }
  }

  startEdit(u: UserProfile): void {
    this.rolesControl.setValue([...u.roles]);
    this.editing.set(u);
  }

  async saveRoles(u: UserProfile): Promise<void> {
    if (this.rolesControl.invalid) {
      this.rolesControl.markAsTouched();
      return;
    }
    this.saving.set(true);
    try {
      await firstValueFrom(this.api.changeRoles(u.id, this.rolesControl.value));
      this.snack.open(`Roles updated for ${u.name}`, undefined, { duration: 2500 });
      this.editing.set(null);
      await this.load();
    } catch (err) {
      this.snack.open(errorMessage(err), 'Dismiss', { duration: 6000 });
    } finally {
      this.saving.set(false);
    }
  }
}
