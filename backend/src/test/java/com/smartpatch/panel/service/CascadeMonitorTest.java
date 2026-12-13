package com.smartpatch.panel.service;

import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.assertThat;

class CascadeMonitorTest {
    @ParameterizedTest
    @CsvSource({"OOO,ONLINE,NONE","OOF,PARTIAL,PANEL_OFFLINE","OFO,PARTIAL,PANEL_OFFLINE",
        "OOFF,PARTIAL,CASCADE_INTERRUPTED","FFF,OFFLINE,DTU_PORT_OFFLINE","FOF,PARTIAL,PANEL_MULTIPLE",
        "O?F,UNKNOWN,MONITOR_STALE","OUU,PARTIAL,PANEL_MULTIPLE","X,UNREACHABLE,NONE","E,EMPTY,NONE"})
    void states(String sample,String state,String diagnosis) {
        List<Map<String,Object>> rows = new ArrayList<>();
        for (char status: sample.toCharArray()) {
            Map<String,Object> row = new HashMap<>();
            row.put("controller",1L);
            row.put("online_status",status=='X' ? "OFFLINE":"ONLINE");
            row.put("port_no",1);
            if (status!='E') row.put("id",rows.size()+1);
            if (status!='U') row.put("confirmed_position",rows.size()+1);
            row.put("communication",status=='O'?"ONLINE":status=='?'?"UNKNOWN":"OFFLINE");
            rows.add(row);
        }
        var bus = PanelMonitoring.summarize(rows);
        assertThat(bus.state()).isEqualTo(state);
        var finding = CascadeMonitor.analyze(bus);
        assertThat(finding==null?"NONE":finding.type()).isEqualTo(diagnosis);
    }
}
