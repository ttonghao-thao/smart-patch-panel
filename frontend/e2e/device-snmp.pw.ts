import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('creates and clears optional switch SNMP settings from device management', async ({ page }) => {
  const user = { menuPaths: assignableMenus.join(','), id: 1, username: 'admin', name: '设备验收', role: 'ADMIN', active: true };
  let asset: Record<string, unknown> | undefined;
  await page.addInitScript((profile) => {
    localStorage.setItem('smart_patch_token', 'device-snmp-test');
    localStorage.setItem('smart_patch_user', JSON.stringify(profile));
  }, user);
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (new URL(route.request().url()).pathname === '/api/system/device-types/options') {
      return route.fulfill({ json: [{ code: 'SWITCH', name: '交换机', enabled: true }, { code: 'DTU', name: 'DTU', enabled: true }] });
    }
    if (path === '/api/auth/me') return route.fulfill({ json: user });
    if (path === '/api/realtime/tickets') return route.fulfill({ status: 503 });
    if (path === '/api/phase2/device-models') return route.fulfill({ json: {
      records: [{ id: 1, model_code: 'SW-24', device_category: 'SWITCH', u_height: 1 }]
    } });
    if (path === '/api/devices/management-overview') {
      const switches = asset ? [asset] : [];
      return route.fulfill({ json: { switches, assets: switches } });
    }
    if (path === '/api/devices' || path === '/api/devices/7') {
      asset = { ...request.postDataJSON(), id: 7, modelCode: 'SW-24', profileStatus: 'READY' };
      return route.fulfill({ json: asset });
    }
    return route.fulfill({ json: { records: [] } });
  });

  await page.goto('/devices');
  await page.getByRole('button', { name: '新增设备', exact: true }).click();
  const dialog = page.getByRole('dialog');
  const field = (label: string) => dialog.locator('.el-form-item').filter({ hasText: label });
  const version = () => field('SNMP版本').locator('.el-select__wrapper');
  const community = () => field('SNMP团体字').getByRole('textbox');
  const save = async (expected: { snmpVersion: string | null; snmpCommunity: string | null }) => {
    await dialog.getByRole('button', { name: '保存', exact: true }).click();
    await expect(dialog).toBeHidden();
    expect(asset).toMatchObject(expected);
  };
  await field('设备ID').getByRole('textbox').fill('SW-OPTIONAL');
  await field('设备型号').locator('.el-select__wrapper').click();
  await page.getByRole('option', { name: 'SW-24', exact: true }).click();
  await expect(version()).toContainText('选填');
  await expect(community()).toHaveAttribute('placeholder', '选填');
  await save({ snmpVersion: null, snmpCommunity: null });

  await page.getByRole('tab', { name: '交换机', exact: true }).click();
  const edit = page.getByRole('row').filter({ hasText: 'SW-OPTIONAL' }).getByRole('button', { name: '编辑' });
  await edit.click();
  await version().click();
  await page.getByRole('option', { name: 'v2c', exact: true }).click();
  await community().fill(' site-ro ');
  await save({ snmpVersion: 'v2c', snmpCommunity: 'site-ro' });

  await edit.click();
  await version().hover();
  await version().locator('.el-select__clear').click();
  await community().clear();
  await save({ snmpVersion: null, snmpCommunity: null });
});
