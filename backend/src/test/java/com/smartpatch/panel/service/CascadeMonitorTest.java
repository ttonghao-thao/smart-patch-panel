package com.smartpatch.panel.service;

import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.assertj.core.api.Assertions.assertThat;

class CascadeMonitorTest {
    @ParameterizedTest
    @CsvSource({"123,OK","124,实际级联地址 [1, 2, 4]","12,缺报地址 [3]","122,异常地址 [2]"})
    void addressesAcrossOptionalPorts(String sample,String expected) {
        var buses = sample.chars().mapToObj(ch -> {
            Map<String,Object> row = new HashMap<>();
            row.put("controller",7L);
            row.put("panel_count",3);
            row.put("id",ch);
            row.put("address",ch-'0');
            if (ch=='1') row.put("port_no",2);
            row.put("online_status","ONLINE");
            row.put("communication","ONLINE");
            return PanelMonitoring.summarize(List.of(row));
        }).toList();
        var cascade = PanelMonitoring.combine(buses);
        assertThat(cascade.summary().state()).isEqualTo("ONLINE");
        if ("OK".equals(expected)) assertThat(cascade.warning()).isNull();
        else assertThat(cascade.warning()).contains(expected);
    }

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
            if (status!='U') row.put("address",rows.size()+1);
            row.put("communication",status=='O'?"ONLINE":status=='?'?"UNKNOWN":"OFFLINE");
            rows.add(row);
        }
        var bus = PanelMonitoring.summarize(rows);
        assertThat(bus.state()).isEqualTo(state);
        var finding = CascadeMonitor.analyze(bus);
        assertThat(finding==null?"NONE":finding.type()).isEqualTo(diagnosis);
    }
}
