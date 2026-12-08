import { HttpErrorResponse } from '@angular/common/http';

// Turns any failed HTTP call into one readable sentence for the UI.
export function errorMessage(err: unknown): string {
  if (err instanceof HttpErrorResponse) {
    if (err.status === 0) {
      return 'Cannot reach the server. Is the API Gateway running?';
    }
    const body = err.error;
    if (body && typeof body === 'object') {
      const fieldErrors = body.fieldErrors as Record<string, string> | undefined;
      if (fieldErrors && Object.keys(fieldErrors).length) {
        return Object.values(fieldErrors).join('. ');
      }
      if (typeof body.message === 'string' && body.message) {
        return body.message;
      }
    }
    if (err.status === 429) return 'Too many requests. Please wait a moment.';
    if (err.status === 403) return 'You do not have permission to do this.';
    if (err.status === 404) return 'Not found.';
    return `Request failed (${err.status}).`;
  }
  return 'Something went wrong.';
}
