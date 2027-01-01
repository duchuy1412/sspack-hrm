import { TestBed } from '@angular/core/testing';
import { RedirectFunction } from '@angular/router';

import { FakeAuth } from '../../../testing/fake-auth';
import { AuthService } from '../../core/auth/auth.service';
import adminRoutes from './admin.routes';

describe('admin routes', () => {
  function defaultTab(auth: FakeAuth) {
    TestBed.configureTestingModule({ providers: [{ provide: AuthService, useValue: auth }] });
    const redirect = adminRoutes[0].children[0].redirectTo as RedirectFunction;
    return TestBed.runInInjectionContext(() => redirect({} as Parameters<RedirectFunction>[0]));
  }

  it('Admin vào tab Vai trò', () => {
    expect(defaultTab(new FakeAuth().signInAs('ADMIN'))).toBe('roles');
  });

  it('PLT-06: HR vào thẳng tab Luồng phê duyệt', () => {
    expect(defaultTab(new FakeAuth().signInAs('HR'))).toBe('approval-workflows');
  });
});
