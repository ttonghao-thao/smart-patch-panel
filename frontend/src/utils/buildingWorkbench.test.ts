import { describe, expect, it } from 'vitest';
import buildingWorkbenchSource from '../pages/BuildingWorkbenchPage.vue?raw';

function countMatches(source: string, pattern: string) {
  return source.split(pattern).length - 1;
}

describe('building workbench info point details', () => {
  it('shows each info point detail label once and keeps inspector values below heading size', () => {
    const sectionStart = buildingWorkbenchSource.indexOf('<section v-if="shouldShowInfoPointDetail"');
    const sectionEnd = buildingWorkbenchSource.indexOf('</aside>', sectionStart);
    const infoPointDetailSection = buildingWorkbenchSource.slice(sectionStart, sectionEnd);

    expect(countMatches(infoPointDetailSection, '<dt>信息点名称</dt>')).toBe(1);
    expect(infoPointDetailSection).toContain('<dt>信息点数量</dt>');
    expect(infoPointDetailSection).toContain('<dt>位置</dt>');

    const inspectorStyles = buildingWorkbenchSource.slice(
      buildingWorkbenchSource.indexOf('.inspector-section h3'),
      buildingWorkbenchSource.indexOf('.tree-context-menu')
    );
    expect(inspectorStyles).toContain('font-size: 16px');
    expect(inspectorStyles).toContain('.inspector-section dl');
    expect(inspectorStyles).toContain('font-size: 14px');
  });

  it('renders the info point operation topology without DTU nodes or fallback device descriptions', () => {
    expect(buildingWorkbenchSource).not.toContain('dtuName?:');
    expect(buildingWorkbenchSource).not.toContain('hasTopologyDtu');
    expect(buildingWorkbenchSource).not.toContain('patchToDtuOk');
    expect(buildingWorkbenchSource).not.toContain('topology-dtu');
    expect(buildingWorkbenchSource).toContain(
      'grid-template-columns: minmax(170px, 1fr) 70px minmax(170px, 1fr) 70px minmax(170px, 1fr)'
    );
    expect(buildingWorkbenchSource).toContain(':class="{ missing: !hasTopologyPatchPanel }"');
    expect(buildingWorkbenchSource).toContain('{{ activeInfoPointTopology.patchPanelName || \'\' }}');
    expect(buildingWorkbenchSource).toContain('{{ activeInfoPointTopology.patchPanelPort || \'\' }}');
  });
});
