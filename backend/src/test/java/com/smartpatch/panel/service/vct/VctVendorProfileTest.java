package com.smartpatch.panel.service.vct;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class VctVendorProfileTest {

    @Test
    void buildsOnlyFixedVendorCommandsWithValidatedInterfaceName() {
        assertThat(VctVendorProfile.HUAWEI_VRP.vctCommands("GigabitEthernet0/0/1"))
            .extracting(VctVendorProfile.CliCommandStep::command)
            .contains("virtual-cable-test", "display interface GigabitEthernet0/0/1 virtual-cable-test");
        assertThat(VctVendorProfile.H3C_COMWARE.vctCommands("GigabitEthernet1/0/1"))
            .extracting(VctVendorProfile.CliCommandStep::command)
            .contains(
                "virtual-cable-test interface GigabitEthernet1/0/1",
                "display virtual-cable-test interface GigabitEthernet1/0/1"
            );
        assertThat(VctVendorProfile.CISCO_IOS.vctCommands("Gi1/0/1"))
            .extracting(VctVendorProfile.CliCommandStep::command)
            .contains("test cable-diagnostics tdr interface Gi1/0/1", "show cable-diagnostics tdr interface Gi1/0/1");
    }

    @Test
    void rejectsInterfaceTextThatCouldInjectCliCommands() {
        assertThatThrownBy(() -> VctVendorProfile.CISCO_IOS.vctCommands("Gi1/0/1\nreload"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("安全格式");
        assertThatThrownBy(() -> VctVendorProfile.HUAWEI_VRP.vctCommands("GE0/0/1 ; reboot"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
