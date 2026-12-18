// Only run against the disposable integration database described in docs/changes/2026-12-18-icons.md.
import { chromium, expect, request } from '@playwright/test'
const baseURL = 'http://127.0.0.1:5173'
const password = process.env.UI_E2E_PASSWORD
if (!password || process.env.IC_DISPOSABLE !== '1') throw Error('Requires disposable IC database')
const api = await request.newContext({baseURL})
async function login(username) {
  const res = await api.post('/api/auth/login',{data:{username,password}})
  expect((res).ok()).toBe(true)
  return res.json()
}
const admin = await login('admin')
const auth = ({token}) => ({Authorization:'Bearer '+token})
const headers = auth(admin)
const types = '/api/system/info-point-types'
const options = async () => (await api.get(types+'/options',{headers})).json()
const ap = async () => (await options()).find(t=>t.code==='AP')
const sample = await api.get('/api/info-points?infoPointId=1',{headers})
expect((await sample.json()).records[0].code).toBe('IC-1-0')
const initial = await ap()
expect(initial.iconKey).toBeNull()
const path = types+'/'+initial.id
const devices = '/api/system/device-types'
const sw = (await (await api.get(devices+'/options',{headers})).json()).find(t=>t.code==='SWITCH')
const switchPath = devices+'/'+sw.id
const browser = await chromium.launch()
const page = await browser.newPage({baseURL,viewport:{width:1440,height:900}})
page.setDefaultTimeout(6000)
await page.route('**/device-panels/default-dtu-1u-front.png', route=>route.fulfill({
  contentType:'image/svg+xml',body:'<svg xmlns="http://www.w3.org/2000/svg" width="1000" height="700"><rect width="1000" height="700" fill="white"/></svg>'
}))
const errors=[]
page.on('pageerror',e=>errors.push(e.message))
page.on('request',r=>{if(/^https?:/.test(r.url()) && !r.url().startsWith(baseURL+'/')) errors.push(new URL(r.url()).hostname)})
await page.addInitScript(({token,user})=>{
  localStorage.smart_patch_token=token
  localStorage.smart_patch_user=JSON.stringify(user)
},admin)
const btn = (locator,name)=>locator.getByRole('button',{name,exact:true})
const dialog = page.getByRole('dialog').last()
const row = page.getByRole('row').filter({has:page.getByText('AP',{exact:true})})
const icons = name=>page.locator('[data-icon="mdi:'+name+'"]')
try {
  for (const role of ['VIEWER','OPERATOR']) {
    const h = auth(await login(role))
    for (const family of [types,'/api/system/device-types']) {
      expect((await api.get(family+'/options',{headers:h})).ok()).toBe(true)
      expect((await api.put(family+'/1',{headers:h,data:{iconKey:'mdi:phone'}})).status()).toBe(403)
    }
  }
  for (const iconKey of ['https://example.org','../x','<svg/>','<b>','mdi:unknown-id']) {
    expect((await api.put(path,{headers,data:{iconKey}})).status()).toBe(400)
  }
  console.log('IC07 permissions and allowlist passed')
  await page.goto('/system/basic-data/info-point-types')
  await btn(row,'编辑').click()
  await btn(dialog,'选择图标').click()
  await dialog.getByPlaceholder(/搜索名称/).fill('printer')
  await btn(dialog,'打印机').press('Enter')
  await btn(dialog,'确认').click()
  await expect(dialog.locator('[data-icon="mdi:printer"]')).toHaveCount(1)
  await btn(dialog,'取消').click()
  expect((await ap()).iconKey).toBeNull()
  await btn(row,'编辑').click()
  await btn(dialog,'选择图标').click()
  await btn(dialog,'安防监控').click()
  await btn(dialog,'门禁').click()
  await btn(dialog,'确认').click()
  await btn(dialog,'保存').click()
  await expect.poll(async()=>(await ap()).iconKey).toBe('mdi:door-closed-lock')
  expect((await api.put(path,{headers,data:{name:initial.name}})).ok()).toBe(true)
  for (const route of ['/system/basic-data/info-point-types','/info-points','/building-workbench?floorId=1','/nms/topology']) {
    await page.goto(route)
    await expect(icons('door-closed-lock').first()).toBeAttached()
    console.log('IC03',route,await icons('door-closed-lock').count())
    if (route.startsWith('/building')) {
      const marker=page.locator('.marker-info').nth(26)
      const old=await marker.getAttribute('style')
      await marker.click()
      await expect(marker).toHaveClass(/selected/)
      await btn(page,'放大').click()
      await btn(page,'缩小').click()
      expect(await marker.getAttribute('style')).toBe(old)
      const box=await marker.boundingBox()
      const saved=page.waitForResponse(r=>r.url().endsWith('/position') && r.request().method()==='PUT')
      await page.mouse.move(box.x+12,box.y+12)
      await page.mouse.down()
      await page.mouse.move(box.x+32,box.y+18,{steps:4})
      await page.mouse.up()
      expect((await saved).ok()).toBe(true)
      expect(await marker.getAttribute('style')).not.toBe(old)
      console.log('IC08 floor selection, zoom and persisted drag passed')
    }
  }
  await page.goto('/system/basic-data/info-point-types')
  await btn(row,'编辑').click()
  await btn(dialog,'恢复默认').click()
  await btn(dialog,'保存').click()
  await expect.poll(async()=>(await ap()).iconKey).toBeNull()
  console.log('IC05 reset and cancel passed')
  const code='IC'+Date.now()
  const data={code,name:code,iconKey:'mdi:gauge',color:'#AF9245'}
  const created=await api.post(types,{headers,data})
  expect((created).ok()).toBe(true)
  const type=await created.json()
  const point={code,name:code,serviceType:code,floorId:2,roomId:2}
  const added=await api.post('/api/info-points',{headers,data:point})
  expect((added).ok()).toBe(true)
  expect((await api.put(types+'/'+type.id,{headers,data:{enabled:false}})).ok()).toBe(true)
  const denied=await api.post('/api/info-points',{headers,data:{...point,code:code+'-B'}})
  expect([400,409]).toContain(denied.status())
  await page.goto('/info-points?infoPointId='+(await added.json()).id)
  await expect(icons('gauge').first()).toBeVisible()
  console.log('IC04/06 disabled custom type passed')
  await page.locator('.el-table__expand-icon').first().click()
  await btn(page,'查看接入').click()
  await btn(page,'登记设备').click()
  for (const [label,value] of [['登记编码',code],['名称',code],['变更原因','IC test']]) {
    await dialog.locator('.el-form-item').filter({hasText:label}).locator('input').fill(value)
  }
  await expect(dialog.getByText('转发模式')).toHaveCount(0)
  for (const [label,value] of [['接入角色','无线接入点'],['转发模式','桥接']]) {
    await dialog.locator('.el-form-item').filter({hasText:label}).locator('.el-select').click()
    await page.getByRole('option',{name:value,exact:true}).click()
  }
  await btn(dialog,'保存').click()
  await expect(page.getByText('AP / 桥接',{exact:true})).toBeVisible()
  await page.getByRole('tab',{name:'该点变化历史'}).click()
  await expect(page.getByText('REGISTER',{exact:true})).toBeVisible()
  const graph = async () => (await api.get('/api/nms/topology/graph?expanded=true',{headers})).json()
  const [asset] = await (await api.get('/api/nms/access/assets?keyword=IC-SW',{headers})).json()
  if (asset) {
    const linked={assetId:asset.id,code:asset.device_id,name:asset.device_id,mode:'SWITCH',
      typeCode:'IGNORED',ip:'192.0.2.99',reason:'IC linked asset'}
    expect((await api.post('/api/nms/access',{headers,data:linked})).ok()).toBe(true)
    const registrations=await (await api.get('/api/nms/access',{headers})).json()
    expect(registrations.find(r=>r.asset_id===asset.id)).toMatchObject({type_code:'SWITCH',ip:'192.0.2.18'})
  }
  const before = await graph()
  expect((await api.put(switchPath,{headers,data:{iconKey:'mdi:tune'}})).ok()).toBe(true)
  await page.goto('/system/basic-data/device-types')
  await expect(icons('tune')).toHaveCount(1)
  await page.goto('/nms/topology')
  await expect(icons('tune')).toHaveCount(2)
  const after = await graph()
  expect(before.paths).toEqual(after.paths)
  expect(before.nodes.map(n=>[n.id,n.status])).toEqual(after.nodes.map(n=>[n.id,n.status]))
  console.log('IC09/11 device type, node status and paths preserved')
  // Mount the real viewer through Vite on a controlled drawing to exercise OpenLayers hit testing.
  await page.evaluate(async () => {
    const vue = performance.getEntriesByType('resource').find(r=>r.name.includes('/deps/vue.js')).name
    const {createApp,h,ref} = await import(vue)
    const {default:Viewer} = await import('/src/components/CadDrawingViewer.vue')
    const root=document.createElement('div')
    root.style.cssText='position:fixed;inset:0;z-index:10000;background:white'
    document.body.append(root)
    const moving=ref(false)
    const app=createApp({render:()=>h(Viewer,{
      url:'/device-panels/default-dtu-1u-front.png',
      markers:[{key:'P1',x:50,y:50,serviceType:'AP',label:'P1',confirmed:true},
        {key:'P2',x:70,y:50,label:'P2',confirmed:false}],
      interaction:moving.value?'move-marker':undefined,interactionKey:'P1',
      onSelect:key=>{root.dataset.selected=key; moving.value=true},
      onMove:(key,xy)=>{root.dataset.moved=JSON.stringify([key,...xy])}
    })})
    app.component('el-button',{render:()=>h('button')})
    app.mount(root)
  })
  const canvas=page.locator('.cad-viewer__canvas')
  await expect(canvas.locator('canvas').last()).toBeVisible()
  const rect=await canvas.boundingBox()
  const x=rect.x+rect.width/2, y=rect.y+rect.height/2
  await expect.poll(async()=>{
    await page.mouse.click(x,y)
    await page.waitForTimeout(350)
    return page.locator('[data-selected="P1"]').count()
  }).toBe(1)
  await page.mouse.move(x,y)
  await page.mouse.down()
  await page.mouse.move(x+42,y+18,{steps:5})
  await page.mouse.up()
  const moved=JSON.parse(await page.locator('[data-moved]').getAttribute('data-moved'))
  expect(moved[0]).toBe('P1')
  expect(moved[1]).toBeGreaterThan(50)
  expect(moved[2]).toBeGreaterThan(50)
  console.log('IC08 CAD marker selected and dragged',moved)
  expect(errors).toEqual([])
  console.log('ACCESS-05 direct AP and forwarding passed')
} finally {
  await api.put(path,{headers,data:{iconKey:initial.iconKey}})
  await api.put(switchPath,{headers,data:{iconKey:sw.iconKey}})
  await browser.close()
  await api.dispose()
}
