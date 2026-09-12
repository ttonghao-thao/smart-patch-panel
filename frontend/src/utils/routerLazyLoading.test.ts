import { describe, expect, it } from 'vitest';
import routerSource from '../router/index.ts?raw';

describe('route-level code splitting', () => {
  it('loads layouts and business pages through dynamic imports', () => {
    expect(routerSource).toContain("const AdminLayout = () => import('../layout/AdminLayout.vue')");
    expect(routerSource).toContain("const LoginPage = () => import('../pages/LoginPage.vue')");
    expect(routerSource).toContain("const ReportCenterPage = () => import('../pages/ReportCenterPage.vue')");
    expect(routerSource).not.toMatch(/import\s+\w+Page\s+from\s+'\.\.\/pages\//);
  });
});
