import { assignableMenus } from '../src/utils/menuAccess';
import { expect, test } from '@playwright/test';

test('顶部全局搜索按信息点 ID 展开链路，切换孤立点并恢复原视图', async ({ page }) => {
  await page.addInitScript(() => {
    localStorage.setItem('smart_patch_token','isolated-search-test');
    localStorage.setItem('smart_patch_user', JSON.stringify({ id:1, role:'VIEWER', name:'只读' }));
  });
  await page.route('**/api/**', async route => {
    const path = new URL(route.request().url()).pathname;
    if (!path.startsWith('/api/')) return route.continue();
    if (path === '/api/auth/me') return route.fulfill({ json: { id: 1, role: 'VIEWER', menuPaths: assignableMenus.join(',') } });
    if (path === '/api/search/global') {
      const { keyword } = route.request().postDataJSON();
      const id = keyword === '6802' ? 1 : 2;
      return route.fulfill({ json:{ records:[{ type:'INFO_POINT', id, code:'GS-'+id }], hasMore:false } });
    }
    if (path === '/api/nms/topology/graph') {
      return route.fulfill({ json:{
        wirelessStatus:'DISABLED',
        nodes:[
          {id:'sw', kind:'SWITCH', name:'Switch'},
          {id:'pp', kind:'PANEL', name:'Panel'},
          {id:'point:1', kind:'POINT', name:'GS-1'},
          {id:'point:2', kind:'POINT', name:'GS-2'}
        ],
        paths:[{ id:'plan', nodes:['sw','pp','point:1'], evidence:'PLANNED_LINK', detail:{ status:'UNKNOWN' } }]
      } });
    }
    return route.fulfill({ json:{ records:[], unhandled:0 } });
  });
  await page.goto('/nms/topology?q=unmatched');
  const input=page.getByRole('combobox',{name:'全局搜索'});
  await expect(page.getByText('当前范围无匹配拓扑')).toBeVisible();
  const search=async (term:string) => {
    await page.keyboard.press('Control+k');
    await input.fill(term);
    await expect(page.locator('.global-search .hit')).toHaveCount(1);
    await input.press('Enter');
  };
  await search('6802');
  await expect(page).toHaveURL(/infoPointId=1/);
  expect(page.url()).not.toContain('6802');
  await expect(page.locator('.canvas [role=button]')).toHaveCount(3);
  await expect(page.locator('.canvas path[stroke="#265dd0"]')).toHaveCount(2);
  await expect(page.locator('.canvas [aria-label="GS-1"] rect').first()).toHaveAttribute('fill','#dbeaff');
  await search('GS-2');
  await expect(page.locator('.canvas [role=button]')).toHaveCount(1);
  await expect(page.getByText('暂无关联路径')).toBeVisible();
  await page.getByRole('button',{name:'返回原视图'}).click();
  await expect(page.getByText('当前范围无匹配拓扑')).toBeVisible();
});
