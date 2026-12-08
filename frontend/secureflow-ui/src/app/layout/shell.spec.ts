import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { OrgRole } from '../core/models';
import { Shell } from './shell';

// Role-aware navigation: each role sees only the screens it can open.
async function navFor(roles: OrgRole[]): Promise<string[]> {
  TestBed.configureTestingModule({
    imports: [Shell],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  const auth = TestBed.inject(AuthService);
  auth.profile.set({
    id: 'p', authUserId: 'a', name: 'Ada', email: 'ada@example.test', organizationId: 'o',
    organizationName: 'Labs', roles, active: true, createdAt: '', updatedAt: '',
  });
  auth.profileState.set('loaded');

  const fixture = TestBed.createComponent(Shell);
  await fixture.whenStable();
  const el = fixture.nativeElement as HTMLElement;
  return Array.from(el.querySelectorAll('mat-nav-list a')).map(a => a.textContent!.replace(/\s+/g, ' ').trim());
}

const everyone = ['Dashboard', 'Projects', 'Organization', 'Roles & permissions'];

describe('Shell navigation', () => {
  it('MEMBER sees no Users or Audit log', async () => {
    const nav = await navFor(['MEMBER']);
    expect(nav.some(t => t.includes('Users'))).toBe(false);
    expect(nav.some(t => t.includes('Audit log'))).toBe(false);
    for (const item of everyone) expect(nav.some(t => t.includes(item))).toBe(true);
  });

  it('VIEWER and MANAGER see Users but not Audit log', async () => {
    for (const role of ['VIEWER', 'MANAGER'] as OrgRole[]) {
      TestBed.resetTestingModule();
      const nav = await navFor([role]);
      expect(nav.some(t => t.includes('Users'))).toBe(true);
      expect(nav.some(t => t.includes('Audit log'))).toBe(false);
    }
  });

  it('ORG_ADMIN sees everything', async () => {
    const nav = await navFor(['ORG_ADMIN']);
    expect(nav.length).toBe(6);
    expect(nav.some(t => t.includes('Audit log'))).toBe(true);
  });

  it('shows the organization name and user in the toolbar', async () => {
    await navFor(['MEMBER']);
    const fixture = TestBed.createComponent(Shell);
    await fixture.whenStable();
    const text = (fixture.nativeElement as HTMLElement).querySelector('mat-toolbar')!.textContent!;
    expect(text).toContain('Labs');
    expect(text).toContain('Ada');
  });
});
