import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';
import { Organization } from '../core/models';
import { PageState } from '../shared/page-state';

/** Your organization (SUPER_ADMIN sees all). ORG_ADMIN edits their own; SUPER_ADMIN edits any. */
@Component({
  selector: 'app-organizations',
  imports: [DatePipe, ReactiveFormsModule, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule, MatIconModule, MatSnackBarModule, PageState],
  styles: `.list { display: grid; gap: 16px; grid-template-columns: repeat(auto-fit, minmax(340px, 1fr)); }`,
  template: `
    <div class="page-header"><h1>{{ auth.hasAnyRole('SUPER_ADMIN') ? 'Organizations' : 'Organization' }}</h1></div>

    <app-page-state [loading]="loading()" [error]="error()" [empty]="orgs().length === 0"
                    emptyText="No organization" emptyIcon="business" (retry)="load()">
      <div class="list">
        @for (o of orgs(); track o.id) {
          <mat-card>
            <mat-card-content>
              @if (editingId() === o.id) {
                <form [formGroup]="form" (ngSubmit)="save(o)" class="form-grid">
                  <mat-form-field appearance="outline">
                    <mat-label>Name</mat-label>
                    <input matInput formControlName="name" />
                    @if (form.controls.name.hasError('required')) { <mat-error>Name is required</mat-error> }
                    @if (form.controls.name.hasError('maxlength')) { <mat-error>At most 150 characters</mat-error> }
                  </mat-form-field>
                  <mat-form-field appearance="outline">
                    <mat-label>Description</mat-label>
                    <textarea matInput formControlName="description" rows="3"></textarea>
                    @if (form.controls.description.hasError('maxlength')) { <mat-error>At most 500 characters</mat-error> }
                  </mat-form-field>
                  <div class="row" style="flex:0">
                    <button mat-flat-button color="primary" type="submit" [disabled]="saving()">Save</button>
                    <button mat-button type="button" (click)="editingId.set(null)">Cancel</button>
                  </div>
                </form>
              } @else {
                <h2>{{ o.name }}</h2>
                <p>{{ o.description || 'No description' }}</p>
                <p class="muted">Created {{ o.createdAt | date: 'mediumDate' }}</p>
                @if (canEdit(o)) {
                  <button mat-stroked-button (click)="edit(o)"><mat-icon>edit</mat-icon> Edit</button>
                }
              }
            </mat-card-content>
          </mat-card>
        }
      </div>
    </app-page-state>
  `,
})
export class Organizations implements OnInit {
  protected readonly auth = inject(AuthService);
  private readonly api = inject(ApiService);
  private readonly snack = inject(MatSnackBar);

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly orgs = signal<Organization[]>([]);
  protected readonly editingId = signal<string | null>(null);
  protected readonly saving = signal(false);
  private readonly myOrgId = computed(() => this.auth.profile()?.organizationId);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(150)]],
    description: ['', Validators.maxLength(500)],
  });

  ngOnInit(): void {
    void this.load();
  }

  protected canEdit(o: Organization): boolean {
    return this.auth.hasAnyRole('SUPER_ADMIN') || (this.auth.hasAnyRole('ORG_ADMIN') && o.id === this.myOrgId());
  }

  async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      this.orgs.set(await firstValueFrom(this.api.organizations()));
    } catch (err) {
      this.error.set(errorMessage(err));
    } finally {
      this.loading.set(false);
    }
  }

  edit(o: Organization): void {
    this.form.setValue({ name: o.name, description: o.description ?? '' });
    this.editingId.set(o.id);
  }

  async save(o: Organization): Promise<void> {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    try {
      const v = this.form.getRawValue();
      const updated = await firstValueFrom(this.api.updateOrganization(o.id, { name: v.name.trim(), description: v.description || null }));
      this.orgs.update(list => list.map(x => (x.id === updated.id ? updated : x)));
      this.editingId.set(null);
      this.snack.open('Organization updated', undefined, { duration: 2500 });
      if (updated.id === this.myOrgId()) {
        await this.auth.loadProfile();   // toolbar shows the organization name
      }
    } catch (err) {
      this.snack.open(errorMessage(err), 'Dismiss', { duration: 6000 });
    } finally {
      this.saving.set(false);
    }
  }
}
