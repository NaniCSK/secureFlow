import { Component, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';

// Same rule as Auth Service's RegisterRequest: upper, lower, digit and special character.
const PASSWORD_RULE = /^(?=.*[A-Z])(?=.*[a-z])(?=.*\d)(?=.*[@$!%*?&]).*$/;

function passwordsMatch(group: AbstractControl): ValidationErrors | null {
  const password = group.get('password')?.value;
  const confirm = group.get('confirm')?.value;
  return password && confirm && password !== confirm ? { mismatch: true } : null;
}

@Component({
  selector: 'app-register',
  imports: [ReactiveFormsModule, RouterLink, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule, MatIconModule, MatProgressBarModule],
  template: `
    <div class="auth-page">
      <mat-card class="auth-card">
        @if (busy()) { <mat-progress-bar mode="indeterminate" /> }
        <mat-card-content>
          <h1><mat-icon color="primary">person_add</mat-icon> Create your account</h1>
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
              <input matInput formControlName="password" type="password" autocomplete="new-password" />
              <mat-hint>8+ characters with upper, lower, number and one of &#64;$!%*?&amp;</mat-hint>
              @if (form.controls.password.hasError('required')) { <mat-error>Password is required</mat-error> }
              @if (form.controls.password.hasError('minlength')) { <mat-error>At least 8 characters</mat-error> }
              @if (form.controls.password.hasError('pattern')) { <mat-error>Needs upper, lower, number and special character</mat-error> }
            </mat-form-field>

            <mat-form-field appearance="outline">
              <mat-label>Confirm password</mat-label>
              <input matInput formControlName="confirm" type="password" autocomplete="new-password" />
            </mat-form-field>
            @if (form.hasError('mismatch') && form.controls.confirm.touched) {
              <p class="form-error">Passwords do not match</p>
            }

            <div class="auth-actions">
              <button mat-flat-button color="primary" type="submit" [disabled]="busy()">Create account</button>
              <span class="muted">Already registered? <a routerLink="/login">Sign in</a></span>
            </div>
          </form>
        </mat-card-content>
      </mat-card>
    </div>
  `,
})
export class Register {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', [Validators.required, Validators.minLength(8), Validators.pattern(PASSWORD_RULE)]],
    confirm: ['', Validators.required],
  }, { validators: passwordsMatch });

  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  async submit(): Promise<void> {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    try {
      const { email, password } = this.form.getRawValue();
      await this.auth.register(email, password);
      // A new account has no organization yet.
      await this.router.navigateByUrl(this.auth.profileState() === 'none' ? '/onboarding' : '/dashboard');
    } catch (err) {
      this.error.set(errorMessage(err));
    } finally {
      this.busy.set(false);
    }
  }
}
