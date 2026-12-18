import fs from 'node:fs'
import assert from 'node:assert/strict'
import { fileURLToPath } from 'node:url'
process.chdir(fileURLToPath(new URL('..', import.meta.url)))
const categories = {
  网络通信: 'ethernet:数据网口:RJ45 ethernet-cable:网络跳线 transit-connection-variant:光纤 router:路由器 router-wireless:无线路由器 access-point:无线接入点:AP,WiFi,无线覆盖 access-point-network:无线控制器:AC server-network-outline:交换机 hub:集线器 lan:局域网 shield-lock:防火墙 bridge:网桥 server:服务器 nas:网络存储 server-network:网络机柜 view-grid:配线架:panel chip:采集控制器:DTU router-network:调制解调器',
  办公终端: 'desktop-classic:台式电脑:PC laptop:笔记本 monitor:显示器 monitor-cellphone:一体机 printer:打印机 scanner:扫描仪 phone-voip:网络电话:IP电话 phone:电话:语音 cellphone:手机 tablet:平板 television:电视:IPTV projector:投影仪 video:视频会议 point-of-sale:收银机:POS card-account-details:读卡器 monitor-dashboard:工控终端',
  安防监控: 'cctv:监控摄像机:camera cctv-off:禁用摄像机 record-rec:录像机 door-closed-lock:门禁:门锁 face-recognition:人脸识别 fingerprint:指纹识别 lock:锁 turnstile:闸机 doorbell:门铃 shield-home:安防主机 alarm-light:报警器 motion-sensor:红外传感器 door-open:门磁 radio-handheld:对讲机',
  物联网楼宇: 'home-automation:物联网网关:IoT leak:传感器 thermometer:温度 water-percent:湿度 smoke-detector:烟感 fire-alert:火警 lightbulb:照明 air-conditioner:空调 meter-electric:电表 power-socket:插座 tune:楼控:DDC elevator:电梯 bullhorn:广播 speaker:音箱 water-alert:水浸 weather-windy:环境监测',
  通用: 'devices:通用设备 connection:接口 dots-horizontal-circle:其他信息点 help-circle:未知设备 vector-point:链路节点 expansion-card:接口模块 power:电源 gauge:仪表 cable-data:理线架'
}
const pack = 'node_modules/@mdi/svg/'
assert.equal(JSON.parse(fs.readFileSync(pack+'package.json')).version,'7.4.47')
const icons = []
for (const [category, group] of Object.entries(categories)) {
  for (const entry of group.split(' ')) {
    const [slug,label,aliases=''] = entry.split(':')
    const svg = fs.readFileSync(pack+'svg/'+slug+'.svg','utf8').trim()
    const path = svg.match(/^<svg xmlns="http:\/\/www.w3.org\/2000\/svg" id="mdi-[a-z0-9-]+" viewBox="0 0 24 24"><path d="([MmLlHhVvCcSsQqTtAaZz0-9., -]+)" \/><\/svg>$/)?.[1]
    assert(path && !icons.some(i=>i.key==='mdi:'+slug || i.path===path),slug)
    icons.push({key:'mdi:'+slug, category, label, keywords:[slug,...aliases.split(',').filter(Boolean)], path})
  }
}
assert(icons.length>=60 && icons.length<=100)
function emit(file, content) {
  if (process.argv.includes('--check')) assert.equal(fs.readFileSync(file,'utf8'),content,file)
  else fs.writeFileSync(file,content)
}
emit('src/icons/mdi.json',JSON.stringify(icons,null,2)+'\n')
emit('../backend/src/main/resources/mdi-keys.txt',icons.map(i=>i.key).join('\n')+'\n')
emit('public/MDI-LICENSE.txt','@mdi/svg 7.4.47 · https://github.com/Templarian/MaterialDesign-SVG · Selected SVG paths extracted without modification.\n'+fs.readFileSync(pack+'LICENSE','utf8').replaceAll('\r',''))
console.log(icons.length,'verified SVG paths')
