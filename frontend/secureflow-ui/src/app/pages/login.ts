import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { AuthService } from '../core/auth.service';
import { GOOGLE_LOGIN_URL } from '../core/config';
import { errorMessage } from '../core/errors';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, RouterLink, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule, MatIconModule, MatProgressBarModule],
  template: `
    <div class="auth-page">
      <mat-card class="auth-card">
        @if (busy()) { <mat-progress-bar mode="indeterminate" /> }
        <mat-card-content>
          <h1><mat-icon color="primary">shield</mat-icon> Sign in to SecureFlow</h1>

          @if (notice()) { <p class="muted">{{ notice() }}</p> }
          @if (error()) { <p class="form-error" role="alert">{{ error() }}</p> }

          <form [formGroup]="form" (ngSubmit)="submit()" class="form-grid">
            <mat-form-field appearance="outline">
              <mat-label>Email</mat-label>
              <input matInput formControlName="email" type="email" autocomplete="email" />
              @if (form.controls.email.hasError('required')) { <mat-error>Email is required</mat-error> }
              @if (form.controls.email.hasError('email')) { <mat-error>Enter a valid email</mat-error> }
            </mat-form-field>

            <mat-form-field appearance="outline">
              <mat-label>Password</mat-label>
              <input matInput formControlName="password" [type]="showPassword() ? 'text' : 'password'" autocomplete="current-password" />
              <button mat-icon-button matSuffix type="button" (click)="showPassword.set(!showPassword())"
                      [attr.aria-label]="showPassword() ? 'Hide password' : 'Show password'">
                <mat-icon>{{ showPassword() ? 'visibility_off' : 'visibility' }}</mat-icon>
              </button>
              @if (form.controls.password.hasError('required')) { <mat-error>Password is required</mat-error> }
            </mat-form-field>

            <div class="auth-actions">
              <button mat-flat-button color="primary" type="submit" [disabled]="busy()">Sign in</button>
              <div class="divider">or</div>
              <button mat-stroked-button type="button" (click)="google()" [disabled]="busy()">
                <mat-icon>login</mat-icon> Continue with Google
              </button>
              <span class="muted">No account? <a routerLink="/register">Create one</a></span>
            </div>
          </form>
        </mat-card-content>
      </mat-card>
    </div>
  `,
})
export class Login {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
  });

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly showPassword = signal(false);
  protected readonly notice = signal<string | null>(this.initialNotice());

  async submit(): Promise<void> {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      const { email, password } = this.form.getRawValue();
      await this.auth.login(email, password);
      const returnUrl = this.route.snapshot.queryParamMap.get('returnUrl');
      await this.router.navigateByUrl(this.auth.profileState() === 'none' ? '/onboarding' : (returnUrl || '/dashboard'));
    } catch (err) {
      this.error.set(errorMessage(err));
    } finally {
      this.busy.set(false);
    }
  }

  google(): void {
    window.location.href = GOOGLE_LOGIN_URL;
  }

  private initialNotice(): string | null {
    const q = inject(ActivatedRoute).snapshot.queryParamMap;
    if (q.get('expired')) return 'Your session expired. Please sign in again.';
    if (q.get('error')) return 'Google sign-in was cancelled or failed. Please try again.';
    return null;
  }
}
