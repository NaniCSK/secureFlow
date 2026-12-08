import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { PageState } from './page-state';

@Component({
  imports: [PageState],
  template: `
    <app-page-state [loading]="loading()" [error]="error()" [empty]="empty()" emptyText="Nothing">
      <p class="content">the data</p>
    </app-page-state>
  `,
})
class Host {
  loading = signal(false);
  error = signal<string | null>(null);
  empty = signal(false);
}

describe('PageState', () => {
  async function render(state: Partial<{ loading: boolean; error: string | null; empty: boolean }>) {
    const fixture = TestBed.createComponent(Host);
    if (state.loading !== undefined) fixture.componentInstance.loading.set(state.loading);
    if (state.error !== undefined) fixture.componentInstance.error.set(state.error);
    if (state.empty !== undefined) fixture.componentInstance.empty.set(state.empty);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const content = el.querySelector('.content')!;
    return { el, contentVisible: !content.closest('[hidden]') };
  }

  it('shows the projected content when there is data', async () => {
    const { el, contentVisible } = await render({});
    expect(contentVisible).toBe(true);
    expect(el.querySelector('mat-spinner')).toBeNull();
  });

  it('hides the content while loading', async () => {
    const { el, contentVisible } = await render({ loading: true });
    expect(contentVisible).toBe(false);
    expect(el.querySelector('mat-spinner')).not.toBeNull();
  });

  it('shows the error with a Retry button', async () => {
    const { el, contentVisible } = await render({ error: 'Boom' });
    expect(contentVisible).toBe(false);
    expect(el.textContent).toContain('Boom');
    expect(el.querySelector('button')?.textContent).toContain('Retry');
  });

  it('shows the empty text', async () => {
    const { el, contentVisible } = await render({ empty: true });
    expect(contentVisible).toBe(false);
    expect(el.textContent).toContain('Nothing');
  });
});
