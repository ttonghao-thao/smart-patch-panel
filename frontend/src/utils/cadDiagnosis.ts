export function cadDiagnosis(code: string, message: string) {
  switch (code) {
    case 'DWG_LAYER_RESTORED': return '已按原图校正图层显示，请核对墙体与设备';
    case 'DWG_LAYER_UNVERIFIED': return '部分图层状态待核实，请与原图对照';
    case 'EMPTY_PREVIEW': return '底图缺少图形，请在复核页修复底图，核对图层和外部参照';
    case 'HIDDEN_PREVIEW': return '请在 CAD 图层中恢复底图显示';
    case 'ROOM_MEASUREMENT_TEXT': return '疑似面积、标高或尺寸未单独创建房间，请核对房号与标注';
    case 'MULTIPORT_ORDER': return '待核对 · 对照引线和原始编号逐口确认，不按文字顺序自动推定';
    case 'OPEN_ROOM_BOUNDARY': return '待核对 · 检查断墙和开口，在图纸工具中补画或修改房间边界';
    case 'DOOR_BOUNDARY_BRIDGES': return '待核对 · 核实门洞两侧的房间边界，再按边界选点';
    case 'ROOM_INSTRUCTION_TEXT': return '待核对 · 对照施工说明与房名，若有遗漏请补录房间';
    case 'SHX_FONT': return '图纸待核对 · 请与原图比对字形、房名和点位编号';
    case 'DXF_AUDIT': return '图纸待核对 · 对照修复记录检查原图，若内容缺失请在 CAD 中检查并另存';
  }
  const evidence = [code, message].join(' ');
  if (/超时|内存不足|(?:^|_)OOM(?:_|\s|$)|转换服务|磁盘|不可用|TIMEOUT/i.test(evidence))
    return '系统问题 · 重试失败楼层，持续失败请将任务号和阶段交管理员排查';
  if (/XREF_NOT_LOADED|未加载外部参照/.test(evidence))
    return '图纸待核对 · 部分外参未加载，请确认引用是否完整，必要时绑定外参后重传';
  if (/文件头|结构受损|损坏|INVALID_DXF/.test(evidence))
    return '图纸问题 · 核对文件完整性，在 CAD 中修复或重新导出 DXF 后上传';
  if (/缺少外参/.test(evidence)) return '图纸问题 · 请绑定缺失外参后重传';
  if (/图框冲突|未找到指定楼层/.test(evidence)) return '图纸问题 · 核对楼层标注、图框和所选范围后重试';
  if (/ENTITY_COVERAGE|UNKNOWN_SYMBOL|未知符号|不支持图元|无法识别/.test(evidence))
    return '识别能力不足 · 定位原图并补录，或调整规则和模板后局部重识别';
  if (/CONFLICT|DUPLICATE|REGISTRATION|ROOM|POINT|重复|未配准|未分配|未检出/.test(evidence))
    return '待核对 · 查看对应楼层的编号、配准和房间归属，未检出不代表原图无点位';
  return '原因待确认 · 对照原图、任务阶段及报告，必要时提供任务号给管理员';
}
