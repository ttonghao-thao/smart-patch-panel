// Read-only browser acceptance against an isolated deployment seeded with mib-evidence.sql.
import { chromium, expect } from '@playwright/test'

const baseURL = process.env.UI_E2E_URL
const password = process.env.UI_E2E_PASSWORD
if (!baseURL || !password) throw Error('请指定隔离环境 UI_E2E_URL 及 UI_E2E_PASSWORD')
const api = process.env.UI_E2E_API_URL || new URL(baseURL).origin
const browser = await chromium.launch()
try {
  for (const [width,height] of [[1366,768],[1440,900],[1920,1080]]) {
    const context=await browser.newContext({baseURL,viewport:{width,height},reducedMotion:'reduce'})
    const auth=await context.request.post(api+'/api/auth/login',{
      data:{username:process.env.UI_E2E_USER || 'admin',password}
    })
    expect(auth.status()).toBe(200)
    await context.addInitScript(({token,user})=>{
      localStorage.setItem('smart_patch_token',token)
      localStorage.setItem('smart_patch_user',JSON.stringify(user))
    },await auth.json())
    const page=await context.newPage()
    const failures=[]
    page.on('pageerror',e=>failures.push(e.message))
    page.on('response',r=>{
      if (new URL(r.url()).pathname.startsWith('/api/nms/mib/') && !r.ok()) failures.push(r.status())
    })
    // Support Vite and Spring on separate loopback ports without substituting responses.
    if (process.env.UI_E2E_API_URL) {
      await page.route(new URL(baseURL).origin+'/api/**',async route=>{
        const u=new URL(route.request().url())
        const response=await route.fetch({url:api+u.pathname+u.search,headers:{...route.request().headers(),origin:api}})
        await route.fulfill({response})
      })
    }
    await page.goto('/phase2/snmp-scan?scanJobId=1')
    await page.getByRole('tab',{name:'MAC 结果'}).click()
    const ipFilter=page.getByPlaceholder('完整终端 IP')
    const downloadButton=page.getByRole('button',{name:'导出本页 CSV'})
    await expect(downloadButton).toBeEnabled()
    for (const ip of ['192.0.2.1','192.0.2.55']) {
      await ipFilter.fill(ip)
      const response=page.waitForResponse(r=>r.url().includes('/results?') && r.url().includes('endpointIp='+ip))
      await ipFilter.press('Enter')
      expect((await (await response).json()).total).toBe(ip==='192.0.2.1'?0:1)
    }
    const pending=page.waitForEvent('download')
    await downloadButton.click()
    const file=await pending
    const csv=await (await import('node:fs/promises')).readFile(await file.path(),'utf8')
    expect(csv).toContain('ip_address,mac_address')
    expect(csv).toContain('switch_mgmt_ip,endpoint_ips')
    expect(csv).toContain('"192.0.2.1","00:11:22:33:44:55"')
    expect(csv).toContain('"192.0.2.1","192.0.2.55"')
    await page.goto('/nms/mac-monitor')
    await page.getByRole('tab',{name:'终端查询'}).click()
    await page.getByPlaceholder('完整 MAC / IPv4 / IPv6').fill('192.0.2.55')
    await page.getByRole('button',{name:'查询轨迹'}).click()
    await expect(page.locator('.mib-evidence')).toContainText('00:11:22:33:44:55')
    await page.getByText('查看拓扑',{exact:true}).click()
    await expect(page.getByPlaceholder('设备、端口、IP、MAC')).toHaveValue('00:11:22:33:44:55')
    await expect(page.locator('svg text').filter({hasText:'00:11:22:33:44:55'})).toBeVisible()
    await page.goto('/info-points?infoPointId=1')
    await page.locator('.el-table__expand-icon').first().click()
    await page.getByRole('button',{name:'查看接入'}).first().click()
    await expect(page.locator('.mib-evidence')).toContainText('192.0.2.55')
    await expect(page.locator('.mib-evidence')).toContainText('P81')
    await page.goto('/nms/switch-ops?switchId=1&devicePortId=1')
    await expect(page.locator('.mib-evidence')).toContainText('192.0.2.55')
    await page.keyboard.press('Escape')
    await page.getByRole('button',{name:'MIB 能力'}).click()
    await expect(page.locator('summary').filter({hasText:'FDB · SUCCESS_DATA'})).toBeVisible()
    await expect(page.getByRole('button',{name:'保存设备策略'})).toBeVisible()
    expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    expect(failures).toEqual([])
    await context.close()
    console.log(width+' × '+height+' passed')
  }
} finally {
  await browser.close()
}
