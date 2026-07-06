package com.smartpatch.panel.importing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ImportModuleTest {

    @Test
    void infoPointTemplateUsesOperationsExcelHeaders() {
        assertThat(ImportModule.INFO_POINTS.headers()).containsExactly(
            "编号",
            "位置",
            "MAC地址",
            "IP地址",
            "归属部门",
            "联系人",
            "电话",
            "等级（重要/普通）",
            "类型（数据/语音）"
        );
    }

    @Test
    void staticLinkTemplateMatchesSampleWorkbookHeaders() {
        assertThat(ImportModule.STATIC_LINKS.headers()).containsExactly(
            "SwitchPortInfo",
            "PannelPortInfo",
            "PointInfo",
            "PointLevel"
        );
    }
}
