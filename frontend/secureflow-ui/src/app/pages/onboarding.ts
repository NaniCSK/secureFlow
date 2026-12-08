import { Clipboard } from '@angular/cdk/clipboard';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';

/**
 * Logged in, but no User Service profile yet. Two ways forward:
 *  1. create a new organization (you become its ORG_ADMIN), or
 *  2. give your account ID to an organization admin so they add you.
 */
@Component({
  selector: 'app-onboarding',
  imports: [ReactiveFormsModule, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule, MatIconModule, MatProgressBarModule],
  template: `
    <div class="auth-page">
      <mat-card class="auth-card">
        @if (busy()) { <mat-progress-bar mode="indeterminate" /> }
        <mat-card-content>
          <h1><mat-icon color="primary">business</mat-icon> Welcome to SecureFlow</h1>
          <p class="muted">You're signed in as {{ auth.claims()?.email }}, but you're not part of an organization yet.</p>

          <h3>Create an organization</h3>
          @if (error()) { <p class="form-error" role="alert">{{ error() }}</p> }
          <form [formGroup]="form" (ngSubmit)="create()" class="form-grid">
            <mat-form-field appearance="outline">
              <mat-label>Your name</mat-label>
              <input matInput formControlName="creatorName" autocomplete="name" />
              @if (form.controls.creatorName.hasError('required')) { <mat-error>Your name is required</mat-error> }
            </mat-form-field>
            <mat-form-field appearance="outline">
              <mat-label>Organization name</mat-label>
              <input matInput formControlName="name" />
              @if (form.controls.name.hasError('required')) { <mat-error>Organization name is required</mat-error> }
              @if (form.controls.name.hasError('maxlength')) { <mat-error>At most 150 characters</mat-error> }
            </mat-form-field>
            <mat-form-field appearance="outline">
              <mat-label>Description (optional)</mat-label>
              <textarea matInput formControlName="description" rows="2"></textarea>
            </mat-form-field>
            <button mat-flat-button color="primary" type="submit" [disabled]="busy()">Create organization</button>
          </form>

          <h3>Or join an existing one</h3>
          <p class="muted">Send this account ID to your organization admin. They add you from the Users page.</p>
          <div class="row">
            <code class="mono">{{ auth.claims()?.sub }}</code>
            <button mat-stroked-button type="button" (click)="copy()">
              <mat-icon>content_copy</mat-icon> {{ copied() ? 'Copied' : 'Copy' }}
            </button>
          </div>
          <div class="auth-actions">
            <button mat-button type="button" (click)="recheck()">I've been added — continue</button>
            <button mat-button type="button" (click)="auth.logout()">Log out</button>
          </div>
        </mat-card-content>
      </mat-card>
    </div>
  `,
})
export class Onboarding {
  protected readonly auth = inject(AuthService);
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  private readonly clipboard = inject(Clipboard);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    creatorName: ['', [Validators.required, Validators.maxLength(150)]],
    name: ['', [Validators.required, Validators.maxLength(150)]],
    description: ['', Validators.maxLength(500)],
  });

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly copied = signal(false);

  async create(): Promise<void> {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      const v = this.form.getRawValue();
      await firstValueFrom(this.api.createOrganization({ name: v.name, description: v.description || null, creatorName: v.creatorName }));
      await this.recheck();
    } catch (err) {
      this.error.set(errorMessage(err));
    } finally {
      this.busy.set(false);
    }
  }

  async recheck(): Promise<void> {
    this.error.set(null);
    try {
      await this.auth.loadProfile();
      if (this.auth.profileState() === 'loaded') {
        await this.router.navigateByUrl('/dashboard');
      } else {
        this.error.set('No organization yet. Ask your admin to add you, or create one above.');
      }
    } catch (err) {
      this.error.set(errorMessage(err));
    }
  }

  copy(): void {
    this.copied.set(this.clipboard.copy(this.auth.claims()?.sub ?? ''));
  }
}
