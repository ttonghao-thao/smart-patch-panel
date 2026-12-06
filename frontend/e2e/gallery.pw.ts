import { expect, test } from '@playwright/test';

test('the shared component gallery is available in development only', async ({ page }) => {
  await page.goto('/dev/ui-gallery');
  const heading = page.getByRole('heading', { name: 'UI Gallery' });
  if (process.env.UI_E2E_PRODUCTION === '1') {
    await expect(page).toHaveURL(/\/login$/);
    await expect(heading).toHaveCount(0);
    return;
  }
  await expect(heading).toBeVisible();
  await expect(page.getByRole('button', { name: '禁用', exact: true })).toBeDisabled();
  await expect(page.getByText('暂无匹配资源')).toBeVisible();
  await expect(page.getByText('配线架 UID 匹配', { exact: true }).first()).toBeVisible();
  await page.getByRole('button', { name: '查看详情' }).click();
  await expect(page.getByRole('dialog', { name: '详情样例' })).toBeVisible();
  await page.keyboard.press('Escape');
  await expect(page.getByRole('dialog', { name: '详情样例' })).toBeHidden();
  await expect(page.locator('.rack-structure .rack-mount-hole')).toHaveCount(18);
  await expect(page.locator('.rack-frame [data-rack-port-id]').first()).toBeVisible();
});

test('unauthenticated workspace requests require login', async ({ page, request }) => {
  await page.goto('/devices');
  await expect(page).toHaveURL(/\/login$/);
  const result = await request.get('/api/devices/management-overview');
  expect([401, 403]).toContain(result.status());
});
