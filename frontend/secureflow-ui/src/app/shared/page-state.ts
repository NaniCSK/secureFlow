import { Component, input, output } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';

/**
 * One place for the three non-happy states of every list/page:
 *   loading -> spinner, error -> message + Retry, empty -> friendly hint.
 * Wraps the page's content and shows it only in the happy state. The content stays
 * instantiated (just hidden), so forms and tables keep their state across reloads.
 */
@Component({
  selector: 'app-page-state',
  imports: [MatProgressSpinnerModule, MatButtonModule, MatIconModule],
  template: `
    @if (loading()) {
      <div class="state"><mat-spinner diameter="36" /></div>
    } @else if (error()) {
      <div class="state error" role="alert">
        <mat-icon>error_outline</mat-icon>
        <span>{{ error() }}</span>
        <button mat-stroked-button (click)="retry.emit()">Retry</button>
      </div>
    } @else if (empty()) {
      <div class="state empty">
        <mat-icon>{{ emptyIcon() }}</mat-icon>
        <span>{{ emptyText() }}</span>
      </div>
    }
    <div [hidden]="loading() || !!error() || empty()"><ng-content /></div>
  `,
  styles: `
    .state { display: flex; align-items: center; justify-content: center; gap: 12px; padding: 32px 16px; color: #555; flex-wrap: wrap; text-align: center; }
    .error { color: #b3261e; }
  `,
})
export class PageState {
  readonly loading = input(false);
  readonly error = input<string | null>(null);
  readonly empty = input(false);
  readonly emptyText = input('Nothing here yet.');
  readonly emptyIcon = input('inbox');
  readonly retry = output<void>();
}
