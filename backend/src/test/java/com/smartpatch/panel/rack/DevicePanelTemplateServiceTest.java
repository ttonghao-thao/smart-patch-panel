package com.smartpatch.panel.rack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DevicePanelTemplateServiceTest {

    private final DevicePanelTemplateService service = new DevicePanelTemplateService();

    @Test
    void switchLayoutCreatesTwentyFourCopperAndFourOpticalPorts() {
        List<DevicePanelTemplateService.GeneratedPort> ports = service.generate("SWITCH_24_4", 28);

        assertEquals(28, ports.size());
        assertEquals("GE1", ports.get(0).portName());
        assertEquals("RJ45", ports.get(0).portType());
        assertEquals(1, ports.get(0).rowNo());
        assertNotNull(ports.get(0).indicatorXPercent());
        assertEquals("SFP28", ports.get(27).portName());
        assertEquals("SFP+", ports.get(27).portType());
    }

    @Test
    void electronicPatchPanelLayoutCreatesStatusIndicatorsForEveryPort() {
        List<DevicePanelTemplateService.GeneratedPort> ports = service.generate("ELECTRONIC_PATCH_24", 24);

        assertEquals(24, ports.size());
        assertTrue(ports.stream().allMatch(port -> port.indicatorXPercent() != null));
        assertTrue(ports.stream().allMatch(port -> port.indicatorYPercent() < port.yPercent()));
        assertEquals("P24", ports.get(23).portName());
    }

    @Test
    void dtuLayoutCreatesManagementPortsFromTheSamplePanel() {
        List<DevicePanelTemplateService.GeneratedPort> ports = service.generate("DTU_RACK_1U", 4);

        assertEquals(List.of("ETH0", "ETH1", "CONSOLE", "USB"), ports.stream().map(DevicePanelTemplateService.GeneratedPort::portName).toList());
        assertTrue(ports.stream().allMatch(port -> port.widthPercent() > 0));
    }

    @Test
    void genericLayoutHonorsRequestedCount() {
        List<DevicePanelTemplateService.GeneratedPort> ports = service.generate("GENERIC", 5);

        assertEquals(5, ports.size());
        assertEquals("P5", ports.get(4).portName());
    }
}
