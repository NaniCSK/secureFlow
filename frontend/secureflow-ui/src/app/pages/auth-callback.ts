import { Component, OnInit, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { AuthService } from '../core/auth.service';
import { errorMessage } from '../core/errors';

/** Landing page after Google login: Auth Service put our tokens in the URL fragment. */
@Component({
  selector: 'app-auth-callback',
  imports: [MatProgressSpinnerModule, RouterLink],
  template: `
    <div class="auth-page">
      @if (error()) {
        <p class="form-error">{{ error() }} <a routerLink="/login">Back to sign in</a></p>
      } @else {
        <mat-spinner diameter="40" />
      }
    </div>
  `,
})
export class AuthCallback implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly error = signal<string | null>(null);

  async ngOnInit(): Promise<void> {
    const fragment = new URLSearchParams(window.location.hash.substring(1));
    const accessToken = fragment.get('accessToken');
    const refreshToken = fragment.get('refreshToken');

    // Remove the tokens from the address bar and history right away.
    history.replaceState(null, '', window.location.pathname);

    if (!accessToken || !refreshToken) {
      this.error.set('Sign-in did not return a session.');
      return;
    }
    try {
      await this.auth.completeOAuthLogin(accessToken, refreshToken);
      await this.router.navigateByUrl(this.auth.profileState() === 'none' ? '/onboarding' : '/dashboard', { replaceUrl: true });
    } catch (err) {
      this.error.set(errorMessage(err));
    }
  }
}
