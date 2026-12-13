import floorPlanSource from '../components/FloorPlan.vue?raw';
import { describe, expect, it } from 'vitest';
import adminLayoutSource from '../layout/AdminLayout.vue?raw';
import routerSource from '../router/index.ts?raw';
import buildingWorkbenchSource from '../pages/BuildingWorkbenchPage.vue?raw';
import infoPointManageSource from '../pages/InfoPointManagePage.vue?raw';
import cadImportSource from '../pages/CadImportPage.vue?raw';

describe('building management workbench', () => {
  it('keeps one building management menu and redirects legacy list routes', () => {
    expect(adminLayoutSource).toContain("{ path: '/building-workbench', label: '楼栋管理'");
    expect(adminLayoutSource).not.toContain("label: '楼栋工作台'");
    expect(adminLayoutSource).not.toContain("label: '楼栋列表'");
    expect(adminLayoutSource).not.toContain("label: '楼层列表'");
    expect(adminLayoutSource).not.toContain("label: '房间列表'");
    expect(routerSource).toContain("{ path: 'buildings', redirect: '/building-workbench' }");
    expect(routerSource).toContain("{ path: 'floors', redirect: '/building-workbench' }");
    expect(routerSource).toContain("{ path: 'rooms', redirect: '/building-workbench' }");
  });

  it('separates whole-building DXF recognition from manual floor-image upload', () => {
    expect(adminLayoutSource).toContain("{ path: '/cad-imports', label: 'CAD图纸识别'");
    expect(routerSource).toContain("path: 'cad-imports', component: CadImportPage");
    expect(routerSource).toContain("path: 'phase3/cad-imports', redirect: '/cad-imports'");
    expect(cadImportSource).toContain("['SUPER_ADMIN', 'ADMIN']");
    expect(cadImportSource).toContain('/review`');
    expect(cadImportSource).toContain('/publish`');
    expect(cadImportSource).toContain('<CadDrawingViewer');
    expect(cadImportSource).toContain(':markers="markers"');
    expect(cadImportSource).toContain('/registration`');
    expect(cadImportSource).toContain('/candidates`');
    expect(cadImportSource).toContain('/regions`');
    expect(cadImportSource).toContain('reviewVersion: detail.value.reviewVersion');
    expect(cadImportSource).toContain('有未保存修改');
    expect(cadImportSource).toContain('取源图点');
    expect(cadImportSource).toContain('取主图点');
    expect(cadImportSource).toContain('sourceSheetId.value = undefined');
    expect(cadImportSource).toContain("{{ detail?.id === row.id ? '收起' : '查看' }}");
    expect(cadImportSource).toContain(':loading="retrying"');
    expect(cadImportSource).toContain("ElMessage.error(readApiErrorMessage(error, '重新解析失败'))");
    expect(cadImportSource).toContain('await loadJobs()');
    expect(buildingWorkbenchSource).toContain("'image/svg+xml'");
    expect(buildingWorkbenchSource).toContain('changePlanZoom(0.25)');
  });

  it('supports only JPG JPEG PNG floor maps and preserves map business bindings', () => {
    expect(buildingWorkbenchSource).toContain('accept=".png,.jpg,.jpeg"');
    expect(buildingWorkbenchSource).not.toContain('.dxf');
    expect(buildingWorkbenchSource).not.toContain('.dwg');
    expect(buildingWorkbenchSource).toContain('业务数据和图标坐标已保留');
    expect(buildingWorkbenchSource).toContain('sendFloorPlanUpload(options, true)');
  });

  it('drags room and real information-point icons and persists percent coordinates', () => {
    expect(buildingWorkbenchSource).toContain('@drag-start="startIconDrag"');
    expect(buildingWorkbenchSource).toContain('@point-open="openInfoPointTarget"');
    expect(buildingWorkbenchSource).toContain('/markers/${id}');
    expect(buildingWorkbenchSource).toContain('/info-points/${point.id}/position');
    expect(buildingWorkbenchSource).toContain("http.get<Record<string, unknown>[]>('/info-points/map-markers'");
    expect(floorPlanSource).toContain('<el-icon aria-hidden="true"><Location /></el-icon>');
    expect(buildingWorkbenchSource).toContain("['legend-marker', item.type.toLowerCase().replace('_', '-')]");
    expect(buildingWorkbenchSource).toContain('<template v-else>{{ item.icon }}</template>');
    expect(buildingWorkbenchSource).toContain('.legend-marker.normal-room');
    expect(buildingWorkbenchSource).toContain('.legend-marker.wiring-room');
    expect(buildingWorkbenchSource).not.toContain("['legend-dot', item.type.toLowerCase().replace('_', '-')]");
    expect(buildingWorkbenchSource).toContain('xPercent');
    expect(buildingWorkbenchSource).toContain('yPercent');
    expect(buildingWorkbenchSource).toContain('v-if="canOperate"');
  });

  it('renders the static-link switch patch-panel and information-point topology', () => {
    expect(buildingWorkbenchSource).not.toContain('class="info-point-topology dtu-topology"');
    expect(buildingWorkbenchSource).toContain("'交换机'");
    expect(buildingWorkbenchSource).toContain("'配线架'");
    expect(buildingWorkbenchSource).toContain("'信息点'");
    expect(buildingWorkbenchSource).toContain('activeInfoPointTopology.patchPanelName');
    expect(buildingWorkbenchSource).toContain('activeInfoPointTopology.switchName');
    expect(buildingWorkbenchSource).toContain("MATCHED: '配线架 UID 匹配'");
    expect(buildingWorkbenchSource).toContain("MISMATCH: '配线架 RFID 核验异常'");
    expect(buildingWorkbenchSource).toContain('配线架 RFID 核验');
    expect(buildingWorkbenchSource).toContain('固定布线');
    expect(buildingWorkbenchSource).toContain("topologyComparisonStatus.value === 'MATCHED'");
    expect(buildingWorkbenchSource).toContain("['MISMATCH', 'STATIC_INVALID']");
  });

  it('uses fuzzy name search and exactly one room type', () => {
    expect(buildingWorkbenchSource).toContain('v-model="searchForm.buildingName"');
    expect(buildingWorkbenchSource).toContain('v-model="searchForm.floorName"');
    expect(buildingWorkbenchSource).toContain('v-model="roomForm.roomType"');
    expect(buildingWorkbenchSource).not.toContain('v-model="roomForm.normalRoom"');
    expect(buildingWorkbenchSource).not.toContain('v-model="roomForm.wiringRoom"');
  });

  it('uses the resource-tree room for repeatable information points and one room marker', () => {
    expect(buildingWorkbenchSource).not.toContain('placeholder="选择房间号/房间名称"');
    expect(buildingWorkbenchSource).not.toContain('DTU位置关联');
    expect(buildingWorkbenchSource).toContain('infoPointCreateDialogVisible');
    expect(buildingWorkbenchSource).toContain('createMarkedInfoPoint');
    expect(buildingWorkbenchSource).toContain("http.post<InfoPointDetail>('/info-points/map-marker'");
    expect(buildingWorkbenchSource).toContain("throw new Error('信息点地图坐标未保存，请重试')");
    expect(buildingWorkbenchSource).toContain("readError(error, '信息点ID已存在或标记位置无效')");
    expect(buildingWorkbenchSource).not.toContain('placeholder="选择信息点"');
    expect(buildingWorkbenchSource).not.toContain('class="selected-marker-room"');
    expect(buildingWorkbenchSource).toContain("['NORMAL_ROOM', 'WIRING_ROOM'].includes(marker.markerType)");
    expect(buildingWorkbenchSource).toContain("router.push({ path: '/racks', query: { roomId: String(marker.targetId) } })");
  });

  it('deletes a selected information-point marker through the information-point ledger API', () => {
    expect(buildingWorkbenchSource).toContain("http.delete(`/info-points/${infoPoint.id}`)");
    expect(buildingWorkbenchSource).toContain('信息点标记及其台账数据已删除');
    expect(buildingWorkbenchSource).toContain(':disabled="(!selectedMarker && !selectedInfoPoint) || actionSaving"');
    expect(buildingWorkbenchSource).toContain("await Promise.all([loadInfoPoints(), loadResourceTree()])");
  });

  it('loads editable information-point types from the same catalog in the map and ledger', () => {
    expect(buildingWorkbenchSource).toContain("useBasicData('info-point-types')");
    expect(buildingWorkbenchSource).toContain('pointCatalog.options(infoPointDialogForm.serviceType)');
    expect(infoPointManageSource).toContain("useBasicData('info-point-types')");
    expect(infoPointManageSource).toContain('pointCatalog.options(form.serviceType)');
  });

  it('uses information-point ID and required location while keeping other attributes optional', () => {
    expect(infoPointManageSource).toContain('label="信息点ID" required');
    expect(infoPointManageSource).toContain('/^[A-Za-z0-9-]+$/');
    expect(infoPointManageSource).not.toContain('label="信息点名称"');
    expect(infoPointManageSource).toContain('label="所属楼栋" required');
    expect(infoPointManageSource).toContain('label="所属楼层" required');
    expect(infoPointManageSource).toContain('label="所属房间" required');
    expect(infoPointManageSource).toContain('label="位置信息"');
    expect(infoPointManageSource).toContain('prop="hostName" label="主机名称"');
  });

  it('keeps information-point template import and export on the same workbook format', () => {
    expect(infoPointManageSource).toContain('@click="downloadTemplate">模板</el-button>');
    expect(infoPointManageSource).toContain('>导入</el-button>');
    expect(infoPointManageSource).toContain('@click="exportPoints">导出</el-button>');
    expect(infoPointManageSource).toContain("'/information-points/import/template', 'info-points-template.xlsx'");
    expect(infoPointManageSource).toContain("'/exports/info-points', 'info-points-export.xlsx'");
    expect(infoPointManageSource).not.toContain('info-points-export.csv');
  });
});
