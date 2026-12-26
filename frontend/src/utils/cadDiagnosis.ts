export function cadDiagnosis(code: string, message: string) {
  const evidence = [code, message].join(' ');
  if (/超时|内存不足|(?:^|_)OOM(?:_|\s|$)|转换服务|磁盘|不可用|TIMEOUT/i.test(evidence))
    return '系统问题 · 重试失败楼层，持续失败请将任务号和阶段交管理员排查';
  if (/XREF_NOT_LOADED|未加载外部参照/.test(evidence))
    return '图纸待核对 · 部分外参未加载，请确认引用是否完整，必要时绑定外参后重传';
  if (/损坏|文件头|缺少外参|图框冲突|未找到指定楼层|INVALID_DXF/.test(evidence))
    return '图纸问题 · 核对楼层标注与图框，绑定缺失外参，修复或另存 DXF 后重传';
  if (/ENTITY_COVERAGE|UNKNOWN_SYMBOL|未知符号|不支持图元|无法识别/.test(evidence))
    return '识别能力不足 · 定位原图并补录，或调整规则和模板后局部重识别';
  if (/CONFLICT|DUPLICATE|REGISTRATION|ROOM|POINT|重复|未配准|未分配|未检出/.test(evidence))
    return '待核对 · 查看对应楼层的编号、配准和房间归属，未检出不代表原图无点位';
  return '原因待确认 · 对照原图、任务阶段及报告，必要时提供任务号给管理员';
}
