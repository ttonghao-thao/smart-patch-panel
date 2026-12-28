package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import org.snmp4j.PDU;
import org.snmp4j.smi.OID;
import org.snmp4j.smi.VariableBinding;
import org.snmp4j.smi.OctetString;
import org.snmp4j.mp.SnmpConstants;
import org.springframework.security.test.context.support.WithMockUser;
import com.smartpatch.panel.controller.SwitchObservationController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "spring.cache.type=none","app.bootstrap-admin.enabled=false","app.nms.snmp.enabled=false"})
@EnabledIfEnvironmentVariable(named="SPP_OPS_POSTGRES_TEST",matches="1")
@Transactional
class MonitoringPostgresTest {
    @Autowired com.smartpatch.panel.controller.RackTopologyController rackTopology;

    @Test @WithMockUser(roles="VIEWER")
    void viewerCannotConfirmPassivePanelWiring() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            rackTopology.confirmWiring(1L, 1L, java.util.Map.of("expectedVersion", 1L), () -> "viewer"))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Autowired com.smartpatch.panel.controller.SearchController search;
    @Autowired com.smartpatch.panel.controller.InfoPointController points;

    @Test
    @WithMockUser(roles="VIEWER")
    void globalSearchFindsProfileAndRoomWithoutExposingPhone() {
        long b = jdbc.queryForObject("insert into buildings(code,name) values('GS','东楼GS') returning id", Long.class);
        long f = jdbc.queryForObject("insert into floors(building_id,name,floor_no) values(?,'3F',3) returning id", Long.class,b);
        long r = jdbc.queryForObject("insert into rooms(floor_id,code,name) values(?,'301','会议室') returning id", Long.class,f);
        long p = jdbc.queryForObject("insert into info_points(code,name,floor_id,room_id) values('GS-031','GS-031',?,?) returning id",Long.class,f,r);
        jdbc.update("insert into info_point_profiles(info_point_id,phone) values(?,'010-68971234')",p);
        var result = search.resources(new com.smartpatch.panel.controller.SearchController.Query("01068971234","",1,20));
        assertThat(result.toString()).contains("GS-031","电话").doesNotContain("68971234");
        assertThat(search.resources(new com.smartpatch.panel.controller.SearchController.Query("东楼GS 301","",1,20)).toString())
            .contains("ROOM","INFO_POINT","会议室","point_count=1");
        assertThat(search.resources(new com.smartpatch.panel.controller.SearchController.Query("东楼GS 301","ALL",1,1)))
            .containsEntry("hasMore",true);
        assertThat(search.resources(new com.smartpatch.panel.controller.SearchController.Query("gs-031","INFO_POINT",1,10)).toString())
            .contains("GS-031");
        var original = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setParameter("keyword","01068971234");
        try {
            org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
            assertThat(points.page(1,10).getTotal()).isEqualTo(1);
        } finally {
            org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(original);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired com.smartpatch.panel.controller.NmsDtuPortalController portal;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;

    @Test
    @WithMockUser(roles="ADMIN")
    void dtuListAndDetailSerializeInventoryArrays() throws Exception {
        long id = jdbc.queryForObject("""
            insert into dtu_controllers(code,name,customer_id,register_addresses,register_positions)
            values ('DETAIL-DTU','DTU','QA',array[5,9],array[1,2]) returning id
            """, Long.class);
        var rows = json.readTree(json.writeValueAsBytes(portal.page(1, 10, "DETAIL-DTU"))).path("records");
        assertThat(rows.size()).isOne();
        var detail = json.readTree(json.writeValueAsBytes(portal.detail(id)));
        assertThat(rows.get(0)).isEqualTo(detail);
        assertThat(detail.path("register_addresses").toString()).isEqualTo("[5,9]");
        assertThat(detail.path("register_positions").toString()).isEqualTo("[1,2]");
        assertThat(detail.path("removed_panel_addresses").toString()).isEqualTo("[]");
    }
    @Autowired PanelMonitoring monitoring;
    @Autowired com.smartpatch.panel.controller.LinkHealthController links;

    @Test
    @WithMockUser(roles="VIEWER")
    void diagnosticsAreReadOnlyAndValidatePagination() throws Exception {
        assertThat(links.search(null,null,null,null,null,null,null,"UNKNOWN","",1,10))
            .containsKeys("rows","total","history","alerts");
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            links.search(null,null,null,null,null,null,null,"UNKNOWN","",1,101))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    @org.springframework.security.test.context.support.WithAnonymousUser
    void anonymousUsersCannotReadLinkEvidence() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            links.search(null,null,null,null,null,null,null,"","",1,10))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Autowired SwitchTrapReceiver traps;
    @Autowired SwitchSnmpBindingService binding;
    @Autowired SwitchObservationController observations;

    @Test
    @WithMockUser(roles="ADMIN")
    void trapRejectionExplainsSourceAndEligibilityWithoutExposingSecrets() {
        String ip = "192.0.2.218";
        byte[] key = "private-community".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var pdu = new PDU();
        pdu.setType(PDU.TRAP);
        pdu.add(new VariableBinding(SnmpConstants.snmpTrapOID, new OID("1.3.6.1.6.3.1.1.5.3")));
        var notice = TrapDecoder.parse(pdu, java.util.Map.of());
        java.util.function.Supplier<String> rejection = () -> {
            traps.record(ip, "v2c", key, notice);
            var last = (java.util.Map<?, ?>) traps.status().get("lastRejection");
            assertThat(last.get("source")).isEqualTo(ip);
            assertThat(last.toString()).doesNotContain("private-community");
            return last.get("reason").toString();
        };
        assertThat(rejection.get()).isEqualTo("unmatched-management-ip");
        Long device = jdbc.queryForObject("""
            insert into devices(device_id,device_type,ip_address,snmp_version,snmp_community)
            values('LAB-TRAP-REJECT','SWITCH',?,'v2c','private-community') returning id
            """, Long.class, ip);
        long id = binding.syncDevice(device);
        jdbc.update("update nms_switches set polling_enabled=false where id=?", id);
        assertThat(rejection.get()).isEqualTo("polling-disabled");
        jdbc.update("update nms_switches set polling_enabled=true, snmp_version='v1' where id=?", id);
        assertThat(rejection.get()).isEqualTo("asset-version-mismatch");
        jdbc.update("update nms_switches set snmp_version='v2c',snmp_community='different' where id=?", id);
        assertThat(rejection.get()).isEqualTo("asset-community-mismatch");
        jdbc.update("update devices set ip_address='192.0.2.219' where id=?", device);
        assertThat(rejection.get()).isEqualTo("asset-ip-mismatch");
        assertThat(jdbc.queryForObject("select count(*) from switch_traps where source_ip=?", Integer.class, ip)).isZero();
    }

    @Test
    @WithMockUser(roles="ADMIN")
    void onlyManagedTrapsHaveOrderedPacketsAndKnownEventsScheduleReview() {
        String ip = "192.0.2.217";
        byte[] key = "lab-trap".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var pdu = new PDU();
        pdu.setType(PDU.TRAP);
        var oid = new OID("1.3.6.1.4.1.999.1");
        pdu.add(new VariableBinding(SnmpConstants.snmpTrapOID,oid));
        pdu.add(new VariableBinding(oid,new OctetString("first")));
        pdu.add(new VariableBinding(oid,new OctetString("second")));
        var notice = TrapDecoder.parse(pdu,java.util.Map.of());
        traps.record(ip,"v2c",key,notice);
        Long device = jdbc.queryForObject("""
            insert into devices(device_id,device_type,ip_address,snmp_version,snmp_community)
            values('LAB-TRAP','SWITCH',?,'v2c','lab-trap') returning id
            """,Long.class,ip);
        long id = binding.syncDevice(device);
        traps.record(ip,"v1",key,notice);
        traps.record(ip,"v2c",new byte[]{1},notice);
        jdbc.update("update nms_switches set device_id=null where id=?",id);
        traps.record(ip,"v2c",key,notice);
        jdbc.update("update nms_switches set device_id=? where id=?",device,id);
        assertThat(jdbc.queryForObject("select count(*) from switch_traps where source_ip=?",Integer.class,ip)).isZero();
        for (int i=0; i<7; i++) traps.record(ip,"v2c",key,notice);
        long trap = jdbc.queryForObject("select id from switch_traps where switch_id=? and repeats=7 and state='UNKNOWN'",Long.class,id);
        assertThat(observations.traps().toString()).contains("PRIVATE").doesNotContain("first","second","lab-trap");
        var page = observations.packets(trap,null);
        assertThat(page.rows()).hasSize(5);
        assertThat(observations.packets(trap,Long.valueOf(page.nextBefore())).rows()).hasSize(2);
        assertThat(observations.packets(trap,null).rows().get(0).get("detail").toString()).containsSubsequence("first","second").doesNotContain("lab-trap");
        assertThat(jdbc.queryForObject("select recheck_at is null from nms_switches where id=?",Boolean.class,id)).isTrue();
        pdu.get(0).setVariable(new OID("1.3.6.1.6.3.1.1.5.4"));
        traps.record(ip,"v2c",key,TrapDecoder.parse(pdu,java.util.Map.of()));
        assertThat(jdbc.queryForObject("select recheck_at is not null from nms_switches where id=?",Boolean.class,id)).isTrue();
        jdbc.update("delete from switch_traps where id=?",trap);
        assertThat(observations.packets(trap,null).rows()).isEmpty();
    }

    @Test
    @WithMockUser(roles="VIEWER")
    void viewerCannotReadPacketValues() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> observations.packets(1,null))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Autowired com.smartpatch.panel.mqtt.MqttMessageProcessor processor;

    @Autowired com.smartpatch.panel.controller.OpsMonitorController ops;
    @Autowired com.smartpatch.panel.controller.PanelMonitoringController ports;

    @Test @WithMockUser(roles="VIEWER")
    void monitorViewerCannotRemoveOrPlace() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ops.removeFromMonitor(1L))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ports.place(1,2,
            new com.smartpatch.panel.controller.PanelMonitoringController.Placement(null,3)))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test @WithMockUser(roles="ADMIN")
    void monitorRemovalAndHeartbeatReuseIdentityAndPlacement() {
        Long id=jdbc.queryForObject("""
            insert into dtu_controllers(code,name,customer_id,online_status)
            values('LAB26','Lab','CUST_001','OFFLINE') returning id
            """,Long.class);
        Long row=jdbc.queryForObject("""
            insert into dtu_panels(dtu_id,panel_id,address,position,identity_key,active)
            values (?,'LABP26',1,2,?,true) returning id
            """,Long.class,id,id+":1");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ports.place(id,row,
            new com.smartpatch.panel.controller.PanelMonitoringController.Placement(null,4)))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class).hasMessageContaining("不允许修改");
        ops.removeFromMonitor(id);
        assertThat(monitoring.cascade(id)).isEmpty();
        processor.process("线架系统/CUST_001/dtu/LAB26/status","""
            {"msg_id":"lab26","timestamp":%d,"dtu_id":"LAB26","type":"STATUS",
             "payload":{"network_status":"online","mqtt_connected":true,"rs485_status":"normal",
                        "panel_count":3,"panel_online":1,"panel_offline":2}}
            """.formatted(System.currentTimeMillis()));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ops.removeFromMonitor(id))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        var result=ports.cascade(id);
        assertThat(result.summary().panels().get(0)).doesNotContainKey("confirmed_position")
            .containsEntry("position",2).containsEntry("address",1).containsEntry("management_port",1);
        assertThat(result.warning()).contains("未核实位置 [1, 2, 3]");
        cascade.check();
        cascade.check();
        assertThat(jdbc.queryForList("select alert_type from alerts where merge_key=?",String.class,"CASCADE:"+id))
            .containsExactly("DTU_PANEL_MISMATCH");
        jdbc.update("update dtu_controllers set panel_count=1 where id=?",id);
        jdbc.update("""
            update dtu_panels set position=1,status_received_at=now(),status_sample_ms=extract(epoch from now())*1000,
                last_success_at=now() where id=?
            """,row);
        assertThat(ports.cascade(id).summary().state()).isEqualTo("ONLINE");
        cascade.check();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,
            "CASCADE:"+id)).isEqualTo("RECOVERED");
    }

    private long registerPanels(long time,int expected,int... addresses) {
        String panels=java.util.Arrays.stream(addresses).mapToObj(i ->
            "{\"panel_id\":\"PANEL_GAP27_"+i+"\",\"address\":"+i+",\"position\":"+i+"}")
            .collect(java.util.stream.Collectors.joining(","));
        processor.process("线架系统/CUST_001/dtu/GAP27/register","""
            {"msg_id":"regGap%d","timestamp":%d,"dtu_id":"GAP27","type":"REGISTER",
            "payload":{"network_type":"ethernet","firmware_version":"lab","uptime":2000,
            "panel_count":%d,"panels":[%s]}}
            """.formatted(time,time,expected,panels));
        return jdbc.queryForObject("select id from dtu_controllers where code='GAP27'",Long.class);
    }

    @Autowired com.smartpatch.panel.controller.DeviceController devices;

    private void summary(long time,int online,int offline) {
        summary(time,online,offline,"normal");
    }

    private void summary(long time,int online,int offline,String status) {
        processor.process("线架系统/CUST_001/dtu/GAP27/status","""
            {"msg_id":"summary%d","timestamp":%d,"dtu_id":"GAP27","type":"STATUS",
             "payload":{"network_status":"online","mqtt_connected":true,"rs485_status":"%s",
                        "panel_online":%d,"panel_offline":%d}}
            """.formatted(time,time,status,online,offline));
    }

    private void heartbeat(long time,int address) {
        heartbeat(time,address,address);
    }

    private void heartbeat(long time,int address,int position) {
        processor.process("线架系统/CUST_001/patchpanel/GAP27/PANEL_GAP27_"+address+"/status","""
            {"msg_id":"beat%d_%d","timestamp":%d,"dtu_id":"GAP27","type":"STATUS",
            "payload":{"panel_id":"PANEL_GAP27_%d","address":%d,"position":%d,"online":true,"last_poll_time":%d,"ports":[]}}
            """.formatted(time,address,time,address,address,position,time));
    }

    private long silentThird(long time) {
        long id=registerPanels(time,3,1,2,3);
        summary(time+1000,2,1);
        heartbeat(time+1500,1);
        assertThat(monitoring.cascade(id).orElseThrow().summary().offline()).isZero();
        heartbeat(time+1600,2);
        summary(time+2000,2,1);
        var bus=monitoring.cascade(id).orElseThrow().summary();
        assertThat(bus.online()).isEqualTo(2);
        assertThat(bus.offline()).isEqualTo(1);
        assertThat(bus.panels().get(2)).containsEntry("runtime_missing",true).containsEntry("communication","OFFLINE");
        assertThat(((java.sql.Timestamp)bus.panels().get(2).get("last_online_at")).getTime()).isEqualTo(time);
        var device=(java.util.Map<?,?>)ops.snapshot(id).get("device");
        assertThat(device.get("panelOffline")).isEqualTo(1);
        assertThat(device.get("panelOnline")).isEqualTo(2);
        cascade.check();
        cascade.check();
        assertThat(jdbc.queryForList("select alert_type from alerts where source_type='DTU' and source_id=?",
            String.class,id)).containsExactly("PANEL_OFFLINE");
        assertThat(jdbc.queryForObject("select title from alerts where merge_key=?",String.class,"BUS:"+id+":1"))
            .contains("PANEL_GAP27_3 离线");
        return id;
    }

    @Test @WithMockUser(roles="ADMIN")
    void freshThirdHeartbeatRecoversAndPreventsDeletion() {
        long t=System.currentTimeMillis()-10000;
        long id=silentThird(t);
        Long asset=(Long)monitoring.cascade(id).orElseThrow().summary().panels().get(2).get("device_id");
        summary(t+2500,3,0);
        cascade.check();
        assertThat(monitoring.cascade(id).orElseThrow().summary().unknown()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,
            "BUS:"+id+":1")).isEqualTo("ACTIVE");
        heartbeat(t+3000,3);
        cascade.check();
        assertThat(monitoring.cascade(id).orElseThrow().summary().online()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,
            "BUS:"+id+":1")).isEqualTo("RECOVERED");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> devices.deleteOffline(asset))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test @WithMockUser(roles="ADMIN")
    void removalRecoversWithoutReopeningInventoryAndAllowsRediscovery() {
        long t=System.currentTimeMillis()-10000;
        long id=silentThird(t);
        Long asset=(Long)monitoring.cascade(id).orElseThrow().summary().panels().get(2).get("device_id");
        assertThat(devices.deleteOffline(asset)).containsEntry("deletedPanels",1);
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,
            "BUS:"+id+":1")).isEqualTo("RECOVERED");
        summary(t+3000,2,1);
        cascade.check();
        var after=monitoring.cascade(id).orElseThrow();
        assertThat(after.warning()).isNull();
        assertThat(after.summary().panels()).hasSize(2);
        assertThat(jdbc.queryForObject("select count(*) from alerts where source_type='DTU' and source_id=? and lifecycle_status='ACTIVE'",
            Integer.class,id)).isZero();
        heartbeat(t+4000,3);
        assertThat(monitoring.cascade(id).orElseThrow().summary().online()).isEqualTo(3);
    }

    @Test void staleSummaryOrWrongTotalsCannotIdentifyAnOfflinePanel() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,3,1,2,3);
        summary(t+1000,2,2);
        heartbeat(t+1500,1);
        heartbeat(t+1600,2);
        assertThat(monitoring.cascade(id).orElseThrow().summary().offline()).isZero();
        summary(t+2000,2,1);
        heartbeat(t+3000,1);
        heartbeat(t+3000,2);
        jdbc.update("update dtu_controllers set panel_summary_ms=panel_summary_ms-300000 where id=?",id);
        assertThat(monitoring.cascade(id).orElseThrow().summary().offline()).isZero();
        jdbc.update("update dtu_controllers set online_status='OFFLINE' where id=?",id);
        assertThat(monitoring.cascade(id).orElseThrow().summary().state()).isEqualTo("UNREACHABLE");
    }

    @Test void tailGapNeedsRegistrationWhenNewerStatusHasNoKnownPosition() {
        long t=System.currentTimeMillis()-5000;
        long id=registerPanels(t,3,1,2);
        var result=monitoring.cascade(id).orElseThrow();
        assertThat(result.warning()).isEqualTo("注册配线架数量为3，实际上报配线架为2，级联位置 [3] 注册缺报，按离线展示");
        assertThat(result.summary().online()).isEqualTo(2);
        assertThat(result.summary().offline()).isEqualTo(1);
        assertThat(result.summary().panels().get(2)).containsEntry("id",null).containsEntry("register_missing",true);
        assertThat(jdbc.queryForObject("select count(*) from dtu_panels where dtu_id=?",Integer.class,id)).isEqualTo(2);
        assertThat((java.util.Map<?,?>)ops.snapshot(id).get("device")).satisfies(device -> {
            assertThat(device.get("panelCount")).isEqualTo(3);
            assertThat(device.get("panelOnline")).isEqualTo(2);
            assertThat(device.get("panelOffline")).isEqualTo(1);
        });
        cascade.check();
        cascade.check();
        assertThat(jdbc.queryForList("select content from alerts where source_type='DTU' and source_id=?",
            String.class,id)).containsExactly(result.warning());
        processor.process("线架系统/CUST_001/patchpanel/GAP27/PANEL_GAP27_3/status","""
            {"msg_id":"back27","timestamp":%d,"dtu_id":"GAP27","type":"STATUS",
            "payload":{"panel_id":"PANEL_GAP27_3","address":3,"position":3,"online":true,"last_poll_time":%d,"ports":[]}}
            """.formatted(t+1000,t+1000));
        assertThat(monitoring.cascade(id).orElseThrow().warning()).isNull();
        registerPanels(t+2000,3,1,2,3);
        cascade.check();
        assertThat(monitoring.cascade(id).orElseThrow().summary().online()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,
            "CASCADE:"+id)).isEqualTo("RECOVERED");
    }

    @Test void middleGapOverridesOldInventoryAndPreservesIdentity() {
        long t=System.currentTimeMillis()-5000;
        long id=registerPanels(t,3,1,2,3);
        Long row=jdbc.queryForObject("select id from dtu_panels where dtu_id=? and address=2",Long.class,id);
        registerPanels(t+1000,3,1,3);
        var result=monitoring.cascade(id).orElseThrow();
        assertThat(result.warning()).contains("级联位置 [2] 注册缺报","请运维人员检查配线架级联关联");
        assertThat(result.summary().panels()).extracting(p -> p.get("communication"))
            .containsExactly("ONLINE","OFFLINE","ONLINE");
        assertThat(result.summary().panels().get(1)).containsEntry("id",row);
        cascade.check();
        registerPanels(t+2000,3,1,2,3);
        cascade.check();
        assertThat(monitoring.cascade(id).orElseThrow().warning()).isNull();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,
            "CASCADE:"+id)).isEqualTo("RECOVERED");
    }

    @Test void repeatedAddressDoesNotInflateOnlineCountOrHideExcess() {
        long id=registerPanels(System.currentTimeMillis(),2,1,2,2);
        var result=monitoring.cascade(id).orElseThrow();
        assertThat(result.summary().online()).isEqualTo(2);
        assertThat(result.warning()).contains("注册配线架数量为2，实际上报配线架为3");
    }

    @Test void emptyRegisterProjectsOnlyReadOnlyOfflineSlots() {
        long id=registerPanels(System.currentTimeMillis(),3);
        var result=monitoring.cascade(id).orElseThrow();
        assertThat(result.summary().offline()).isEqualTo(3);
        assertThat(result.warning()).contains("实际上报配线架为0","级联位置 [1, 2, 3] 注册缺报，按离线展示");
        cascade.check();
        assertThat(jdbc.queryForObject("select count(*) from dtu_panels where dtu_id=?",Integer.class,id)).isZero();
    }

    @Test void missingRegisterEntryAndDelayedStatusCannotRemoveOwnership() {
        long t=System.currentTimeMillis()-5000;
        String topic="线架系统/CUST_001/dtu/MONTST/register";
        String register="""
            {"msg_id":"reg%d","timestamp":%d,"dtu_id":"MONTST","type":"REGISTER",
            "payload":{"network_type":"ethernet","firmware_version":"lab","uptime":2000,
            "panel_count":%d,"panels":[%s]}}
            """;
        processor.process(topic,register.formatted(1,t,1,"""
            {"panel_id":"PANEL_MONTST_1","address":1,"position":1}
            """));
        Long id=jdbc.queryForObject("select id from dtu_controllers where code='MONTST'",Long.class);
        jdbc.update("insert into dtu_management_ports values (?,2)",id);
        jdbc.update("update dtu_panels set management_port=2,confirmed_position=1 where dtu_id=?",id);
        String status="""
            {"msg_id":"s%d","timestamp":%d,"dtu_id":"MONTST","type":"STATUS",
            "payload":{"panel_id":"PANEL_MONTST_1","address":1,"position":1,"online":%s,"last_poll_time":%d,"ports":[]}}
            """;
        String path="线架系统/CUST_001/patchpanel/MONTST/PANEL_MONTST_1/status";
        processor.process(path,status.formatted(1,t+500,true,t));
        assertThat(monitoring.load(id).get(0).state()).isEqualTo("ONLINE");
        processor.process(path,status.formatted(2,t+2000,false,t));
        processor.process(topic,register.formatted(2,t+2500,0,""));
        processor.process(path,status.formatted(3,t+1000,true,t+1000));
        var bus=monitoring.load(id).get(0);
        assertThat(bus.state()).isEqualTo("OFFLINE");
        assertThat(bus.port()).isEqualTo(1);
        assertThat(bus.panels()).hasSize(1);
        assertThat(bus.panels().get(0)).containsEntry("position",1);
        assertThat(jdbc.queryForObject("select round(extract(epoch from last_success_at::timestamptz)*1000) from dtu_panels where dtu_id=?",
            Long.class,id)).isEqualTo(t);
    }

    @Test void outageKeepsOwnershipAndRequiresNewSuccessfulSample() {
        Long id=jdbc.queryForObject("""
            insert into dtu_controllers(code,name,customer_id,online_status)
            values('LAB-MON','lab','CUST_001','ONLINE') returning id
            """,Long.class);
        jdbc.update("insert into dtu_management_ports values (?,1),(?,2)",id,id);
        jdbc.update("""
            insert into dtu_panels(dtu_id,panel_id,address,identity_key,management_port,confirmed_position,
                status_received_at,status_sample_ms,last_success_at,active,offline_since)
            values (?,'P-LAB',7,?,1,1,now()-interval '1 second',extract(epoch from now())*1000-1000,
                now()-interval '20 seconds',true,now()-interval '10 seconds')
            """,id,id+":7");
        assertThat(monitoring.load(id)).extracting(PanelMonitoring.Bus::state).containsExactly("OFFLINE");
        jdbc.update("update dtu_controllers set online_status='OFFLINE' where id=?",id);
        assertThat(monitoring.load(id).get(0).state()).isEqualTo("UNREACHABLE");
        jdbc.update("update dtu_controllers set online_status='ONLINE' where id=?",id);
        assertThat(monitoring.load(id).get(0).state()).isEqualTo("UNKNOWN");
        jdbc.update("""
            update dtu_panels set offline_since=null,last_success_at=now()+interval '1 second',
            status_received_at=now()+interval '1 second',status_sample_ms=extract(epoch from now())*1000+1000 where dtu_id=?
            """,id);
        var bus=monitoring.load(id).get(0);
        assertThat(bus.state()).isEqualTo("ONLINE");
        assertThat(bus.panels().get(0)).containsEntry("position",null).containsEntry("panel_id","P-LAB");
    }

    @Autowired CascadeMonitor cascade;

    @Test void oneCascadeAlertSurvivesMissingSamplesAndRecoversOnHeartbeat() {
        Long id=jdbc.queryForObject("""
            insert into dtu_controllers(code,name,customer_id,online_status)
            values('LAB-CASCADE','Lab','CUST_001','ONLINE') returning id
            """,Long.class);
        jdbc.update("insert into dtu_management_ports values (?,1)",id);
        jdbc.update("""
            insert into dtu_panels(dtu_id,panel_id,address,identity_key,management_port,position,
                status_received_at,status_sample_ms,last_success_at,active,offline_since)
            select ?,'P-'||g,g,'lab:'||g,1,g,now(),extract(epoch from now())*1000,now()-interval '1 minute',true,
                   case when g>1 then now()-interval '10 seconds' end from generate_series(1,3) g
            """,id);
        cascade.check();
        cascade.check();
        String key="BUS:"+id+":1";
        assertThat(jdbc.queryForList("select alert_type from alerts where merge_key=?",String.class,key))
            .containsExactly("CASCADE_INTERRUPTED");
        var rows=monitoring.load(id).get(0).panels();
        assertThat(rows.get(0).get("alert_id")).isNull();
        assertThat(rows.get(1).get("alert_id")).isNotNull().isEqualTo(rows.get(2).get("alert_id"));
        jdbc.update("update dtu_panels set status_received_at=null where dtu_id=?",id);
        cascade.check();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,key)).isEqualTo("ACTIVE");
        jdbc.update("update dtu_panels set status_received_at=now(),last_success_at=now(),offline_since=null where dtu_id=?",id);
        cascade.check();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,key)).isEqualTo("RECOVERED");
    }

    @Autowired SwitchDiagnostics diagnostics;

    @Test void restartNeedsBothUptimeAndVerifiedTrap() {
        Long id=jdbc.queryForObject("""
            insert into nms_switches(switch_code,switch_name,mgmt_ip,last_poll_time,last_successful_poll_at,
                polling_enabled,collection_status,online_status) values('LAB-BOOT','Restart fixture','192.0.2.222',
                now(),now(),true,'COMPLETE','ONLINE') returning id
            """,Long.class);
        jdbc.update("""
            insert into switch_metrics(switch_id,sampled_at,metrics) values
                (?,now()-interval '5 minutes','{"ticks":94000}'),(?,now(),'{"ticks":100}')
            """,id,id);
        jdbc.update("""
            insert into switch_traps(switch_id,source_ip,received_at,version,oid,event_type,state,bindings)
            values (?,'192.0.2.222',now()-interval '10 seconds','v2c','1.3.6.1.6.3.1.1.5.1','COLD_START','PENDING','{}')
            """,id);
        diagnostics.analyze();
        String key="SWITCH_RESTART:"+id;
        assertThat(jdbc.queryForList("select id from alerts where merge_key=?",key)).isEmpty();
        jdbc.update("update switch_traps set state='REVIEWED' where switch_id=?",id);
        diagnostics.analyze();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,key)).isEqualTo("ACTIVE");
        jdbc.update("insert into switch_metrics(switch_id,sampled_at,metrics) values(?,now()+interval '1 minute','{\"ticks\":6100}')",id);
        jdbc.update("update nms_switches set last_successful_poll_at=now()+interval '1 minute' where id=?",id);
        diagnostics.analyze();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,key)).isEqualTo("RECOVERED");
    }

    @Autowired NmsMacMonitoringService mac;

    @Test void policyRoundTripRetainsUnspecifiedFields() {
        Long device=jdbc.queryForObject("insert into devices(device_id,device_type) values('LAB-EDIT','SWITCH') returning id",Long.class);
        Long port=jdbc.queryForObject("insert into ports(device_id,port_id,port_name) values(?,1,'Gi1') returning id",Long.class,device);
        mac.upsertPolicy(java.util.Map.of("devicePortId",port,"important",true,"baselineMbps",1000),"test");
        mac.upsertPolicy(java.util.Map.of("devicePortId",port,"baselineMbps",100),"test");
        var page=mac.pagePolicies(1,10,null,device,null,"ACTIVE");
        @SuppressWarnings("unchecked")
        var rows=(java.util.List<java.util.Map<String,Object>>)page.get("records");
        assertThat(rows.get(0)).containsEntry("important",true).containsEntry("baseline_mbps",100);
    }

    @Test void simultaneousSightingsAndVlansAreNotMoves() {
        Long device=jdbc.queryForObject("insert into devices(device_id,device_type) values('LAB-FDB','SWITCH') returning id",Long.class);
        Long id=jdbc.queryForObject("""
            insert into nms_switches(device_id,switch_code,switch_name,mgmt_ip,last_poll_time,last_successful_poll_at,
                polling_enabled,collection_status,online_status) values(?,'LAB-FDB','Test','192.0.2.223',
                now(),now(),true,'COMPLETE','ONLINE') returning id
            """,Long.class,device);
        jdbc.update("insert into ports(device_id,port_id,port_name) select ?,i,'Gi'||i from generate_series(1,2) i",device);
        jdbc.update("""
            insert into nms_switch_ports(switch_id,if_index,device_port_id,status,last_poll_time)
            select ?,port_id,id,'ACTIVE',now() from ports where device_id=?
            """,id,device);
        jdbc.update("""
            insert into nms_mac_policies(device_port_id,policy_name,port_role,status)
            select id,'policy'||id,'NORMAL_TERMINAL','ACTIVE' from ports where device_id=?
            """,device);
        jdbc.update("""
            insert into switch_metrics(switch_id,metrics,sampled_at)
            select ?,'{}',now()-i*interval '20 seconds' from generate_series(0,5) i
            """,id);
        jdbc.update("""
            insert into nms_mac_snapshots(switch_id,switch_port_id,device_port_id,mac_address,vlan_id,snapshot_time)
            select p.switch_id,p.id,p.device_port_id,'02:00:00:00:00:01',p.if_index,now()-i*interval '20 seconds'
            from nms_switch_ports p cross join generate_series(0,5) i where p.switch_id=?
            """,id);
        mac.analyzeRecentSnapshots();
        assertThat(jdbc.queryForList("select event_type from nms_mac_events where switch_id=?",id)).isEmpty();
        jdbc.update("update nms_mac_snapshots set vlan_id=10 where switch_id=?",id);
        mac.analyzeRecentSnapshots();
        assertThat(jdbc.queryForList("select event_type from nms_mac_events where switch_id=?",String.class,id))
            .containsExactly("MAC_DRIFT");
        jdbc.update("""
            delete from nms_mac_snapshots s using nms_switch_ports sp where s.switch_id=? and s.switch_port_id=sp.id
            and mod(extract(epoch from now()-s.snapshot_time)::int/20,2)=sp.if_index-1
            """,id);
        mac.analyzeRecentSnapshots();
        assertThat(jdbc.queryForObject("""
            select (detail_json->>'moves')::int from nms_mac_events where switch_id=? and event_type='MAC_FLAPPING'
            """,Integer.class,id)).isEqualTo(5);
    }

    @Test void counterWrapResetAndRestart() {
        assertThat(jdbc.queryForList("""
            select switch_delta(jsonb_build_object('ticks',100,'crc',jsonb_build_object('1',before_val)),
                jsonb_build_object('ticks',tick,'crc',jsonb_build_object('1',after_val)),'crc','1')::bigint
            from (values (4294967293,3,101),(300,1,102),(5,6,1),(1,5,110)) v(before_val,after_val,tick)
            """,Long.class)).containsExactly(6L,null,null,4L);
    }

    @Test @WithMockUser(roles="ADMIN")
    void cascadesKeepOneControllerAndItsOwnLastOnline() {
        long t=System.currentTimeMillis()-5000;
        long id=registerPanels(t,2,2,1);
        registerPanels(t+100,2,1,2);
        jdbc.update("insert into dtu_controllers(code,name,customer_id,online_status) values('OTHER29','B','CUST_001','ONLINE')");
        jdbc.update("insert into dtu_management_ports values (?,1)",id);
        jdbc.update("update dtu_panels set management_port=1 where dtu_id=? and address=1",id);
        jdbc.update("update dtu_controllers set last_online_at=timestamp '2026-01-01' where id=?",id);
        processor.process("线架系统/CUST_001/dtu/GAP27/status","""
            {"msg_id":"off29","timestamp":%d,"dtu_id":"GAP27","type":"STATUS",
             "payload":{"network_status":"offline","mqtt_connected":false,"rs485_status":"normal",
                        "panel_online":0,"panel_offline":2}}
            """.formatted(t+200));
        var rows=ports.cascades().stream().map(PanelMonitoring.Cascade::summary).toList();
        assertThat(rows).extracting(PanelMonitoring.Bus::code).containsOnlyOnce("GAP27","OTHER29");
        var bus=rows.stream().filter(b -> b.dtuId()==id).findFirst().orElseThrow();
        assertThat(bus.controller().lastOnlineAt()).isEqualTo(java.sql.Timestamp.valueOf("2026-01-01 00:00:00"));
        assertThat(bus.controller().canDelete()).isTrue();
        assertThat(bus.panels()).extracting(p -> p.get("address")).containsExactly(1,2);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ports.place(id,1,
            new com.smartpatch.panel.controller.PanelMonitoringController.Placement(2,null)))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test void registrationChecksAddressAndProtocolIdentity() {
        long t=System.currentTimeMillis()-5000;
        long id=registerPanels(t,1,247);
        assertThat(monitoring.cascade(id).orElseThrow().summary().panels())
            .anyMatch(p -> "PANEL_GAP27_247".equals(p.get("panel_id")));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> registerPanels(t+1,1,248))
            .hasMessageContaining("address");
        // The same panel_id reported under another address stays a conflict instead of rebinding the asset.
        processor.process(
            "线架系统/CUST_001/patchpanel/GAP27/PANEL_GAP27_247/status","""
            {"msg_id":"wrong247","timestamp":%d,"dtu_id":"GAP27","type":"STATUS",
             "payload":{"panel_id":"PANEL_GAP27_247","address":1,"position":1,"online":true,"last_poll_time":%d,"ports":[]}}
            """.formatted(t+2,t+2));
        assertThat(jdbc.queryForList("select address from dtu_panels where dtu_id=? and active",Integer.class,id))
            .containsExactly(247);
    }

    @Test void registrationAcceptsCustomPanelIdWithoutChangingAssetIdentity() {
        long t=System.currentTimeMillis()-5000;
        processor.process("线架系统/CUST_001/dtu/GAP27/register","""
            {"msg_id":"regCustom%d","timestamp":%d,"dtu_id":"GAP27","type":"REGISTER",
            "payload":{"network_type":"cellular","firmware_version":"lab","uptime":2000,"panel_count":1,
            "panels":[{"panel_id":"RACK-A-P01","address":5,"position":1}]}}
            """.formatted(t,t));
        long id=jdbc.queryForObject("select id from dtu_controllers where code='GAP27'",Long.class);
        assertThat(jdbc.queryForMap("select panel_id,address,position from dtu_panels where dtu_id=?",id))
            .containsEntry("panel_id","RACK-A-P01").containsEntry("address",5).containsEntry("position",1);
        assertThat(jdbc.queryForObject(
            "select device_id from devices where id=(select device_id from dtu_panels where dtu_id=?)",String.class,id))
            .isEqualTo("PANEL_GAP27_5");
        processor.process("线架系统/CUST_001/patchpanel/GAP27/RACK-A-P01/status","""
            {"msg_id":"customStatus%d","timestamp":%d,"dtu_id":"GAP27","type":"STATUS",
             "payload":{"panel_id":"RACK-A-P01","address":5,"position":1,"online":true,"last_poll_time":%d,"ports":[]}}
            """.formatted(t+1000,t+1000,t+1000));
        assertThat(jdbc.queryForObject("select online from dtu_panels where dtu_id=?",Boolean.class,id)).isTrue();
    }

    @Test @WithMockUser(roles="ADMIN")
    void placementCannotMoveRegisteredAssetToAnotherDtu() {
        long t=System.currentTimeMillis()-5000;
        long id=registerPanels(t,1,1);
        var original=ports.cascade(id).summary().panels().get(0);
        Long asset=(Long)original.get("device_id");
        processor.process("线架系统/CUST_001/dtu/SECOND29/register","""
            {"msg_id":"second29","timestamp":%d,"dtu_id":"SECOND29","type":"REGISTER",
             "payload":{"network_type":"ethernet","firmware_version":"lab","uptime":2000,
             "panel_count":1,"panels":[{"panel_id":"PANEL_SECOND29_1","address":1,"position":1}]}}
            """.formatted(t));
        long other=jdbc.queryForObject("select id from dtu_controllers where code='SECOND29'",Long.class);
        assertThat(ports.cascade(other).summary().panels().get(0).get("device_id")).isNotEqualTo(asset);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> devices.updateRackPlacement(asset,
            new com.smartpatch.panel.controller.DeviceController.RackPlacementRequest(null,null,other)))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class).hasMessageContaining("注册归属");
        registerAt(t+1,1,2,1);
        assertThat(ports.cascade(id).summary().panels()).extracting(p -> p.get("address")).containsExactly(2);
        assertThat(ports.cascade(id).warning()).isNull();
        assertThat(jdbc.queryForList("select device_id from dtu_panels where dtu_id=?",Long.class,id))
            .contains(asset).hasSize(2).doesNotHaveDuplicates();
    }

    @Test @WithMockUser(roles="VIEWER")
    void sparseAddressesDoNotInventOfflineAssets() {
        long id=registerOrder(System.currentTimeMillis(),1,2);
        var result=ports.cascade(id);
        assertThat(result.summary().panels()).extracting(p -> p.get("address")).containsExactly(3,5);
        assertThat(result.summary().online()).isEqualTo(2);
        assertThat(result.summary().offline()).isZero();
        assertThat(result.warning()).isNull();
        assertThat(((java.util.Map<?,?>)ops.snapshot(id).get("device")).get("panelOffline")).isEqualTo(0);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"3,5","5,3"})
    @WithMockUser(roles="ADMIN")
    void sparseCensusLocatesOneSilentMemberAndRecovers(int online,int offline) {
        long t=System.currentTimeMillis()-10000;
        long id=registerOrder(t,1,2);
        summary(t+1000,1,1);
        var pending=ports.cascade(id).summary();
        assertThat(pending.unknown()).isEqualTo(2);
        assertThat(pending.panels()).noneMatch(p -> Boolean.TRUE.equals(p.get("can_delete")));
        heartbeat(t+1500,online,online==3 ? 1 : 2);
        var result=ports.cascade(id);
        if (offline==3) assertThat(result.warning()).contains("应同时离线").doesNotContain("地址");
        else assertThat(result.warning()).isNull();
        assertThat(result.summary().online()).isEqualTo(1);
        assertThat(result.summary().offline()).isEqualTo(1);
        var silent=result.summary().panels().stream().filter(p -> p.get("address").equals(offline)).findFirst().orElseThrow();
        assertThat(silent).containsEntry("runtime_missing",true).containsEntry("can_delete",true);
        assertThat(((java.util.Map<?,?>)ops.snapshot(id).get("device")).get("panelOffline")).isEqualTo(1);
        cascade.check();
        var types=jdbc.queryForList("select alert_type from alerts where source_type='DTU' and source_id=?",String.class,id);
        if (offline==3) assertThat(types).containsExactlyInAnyOrder("PANEL_OFFLINE","DTU_PANEL_MISMATCH");
        else assertThat(types).containsExactly("PANEL_OFFLINE");
        summary(t+2000,2,0);
        heartbeat(t+2500,offline,offline==3 ? 1 : 2);
        cascade.check();
        assertThat(ports.cascade(id).summary().online()).isEqualTo(2);
        assertThat(jdbc.queryForList("select alert_type from alerts where source_type='DTU' and source_id=? and lifecycle_status='ACTIVE'",
            String.class,id)).isEmpty();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> devices.deleteOffline((Long)silent.get("device_id")))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test @WithMockUser(roles="ADMIN")
    void sparseAllOfflineRequiresFreshTotalsAndSupportsDeletion() {
        long t=System.currentTimeMillis()-10000;
        long id=registerOrder(t,1,2);
        summary(t+1000,0,2);
        assertThat(ports.cascade(id).summary().offline()).isEqualTo(2);
        jdbc.update("update dtu_controllers set panel_summary_ms=panel_summary_ms-300000 where id=?",id);
        assertThat(ports.cascade(id).summary().offline()).isZero();
        summary(t+2000,0,2);
        var panels=ports.cascade(id).summary().panels();
        assertThat(panels).allMatch(p -> Boolean.TRUE.equals(p.get("runtime_missing")));
        assertThat(devices.deleteOffline((Long)panels.get(1).get("device_id"))).containsEntry("deletedPanels",1);
        var remaining=ports.cascade(id);
        assertThat(remaining.summary().panels()).extracting(p -> p.get("address")).containsExactly(3);
        assertThat(remaining.summary().offline()).isEqualTo(1);
        assertThat(remaining.warning()).isNull();
    }

    @Test @WithMockUser(roles="VIEWER")
    void sparseIncompleteRegistrationCannotAuthorizeHistoricalDeletion() {
        long t=System.currentTimeMillis()-10000;
        long id=registerOrder(t,1,2);
        registerAt(t+100,2,3,1);
        summary(t+1000,1,1);
        heartbeat(t+1500,3,1);
        var result=ports.cascade(id);
        assertThat(result.summary().offline()).isEqualTo(1);
        assertThat(result.summary().panels()).noneMatch(p -> Boolean.TRUE.equals(p.get("can_delete")));
        assertThat(result.warning()).contains("级联位置 [2] 注册缺报");
        assertThat(result.summary().panels().get(1)).containsEntry("panel_id","PANEL_GAP27_5");
        heartbeat(t+2000,5,2);
        assertThat(ports.cascade(id).warning()).isNull();
        summary(t+3000,0,2);
        assertThat(ports.cascade(id).summary().offline()).isEqualTo(2);
    }

    @Autowired DeviceManagementService management;
    @Autowired PortOverviewService portOverview;
    @Autowired NmsTopologyService topology;

    private long registerOrder(long time,int first,int second) {
        processor.process("线架系统/CUST_001/dtu/GAP27/register","""
            {"msg_id":"order%d","timestamp":%d,"dtu_id":"GAP27","type":"REGISTER",
             "payload":{"network_type":"ethernet","firmware_version":"lab","uptime":2000,
             "panel_count":2,"panels":[{"panel_id":"PANEL_GAP27_3","address":3,"position":%d},
                                      {"panel_id":"PANEL_GAP27_5","address":5,"position":%d}]}}
            """.formatted(time,time,first,second));
        return jdbc.queryForObject("select id from dtu_controllers where code='GAP27'",Long.class);
    }

    @Test @WithMockUser(roles="VIEWER")
    @SuppressWarnings("unchecked")
    void registeredPhysicalOrderReachesAssetsPortsMonitorAndTopology() {
        long id=registerOrder(System.currentTimeMillis()-5000,2,1);
        jdbc.update("update dtu_panels set confirmed_position=77 where dtu_id=? and address=3",id);
        var result=management.overview("GAP27","CUST_001",null,null,null);
        var groups=(java.util.List<java.util.Map<String,Object>>)result.get("dtuGroups");
        var children=(java.util.List<java.util.Map<String,Object>>)groups.get(0).get("panels");
        assertThat(children).extracting(p -> p.get("modbusAddress")).containsExactly(5,3);
        assertThat(children).extracting(p -> p.get("chainPosition")).containsExactly(1,2);
        var panel=ports.cascade(id).summary().panels().get(1);
        assertThat(panel).containsEntry("address",3).containsEntry("position",2).doesNotContainKey("confirmed_position");
        assertThat(topology.rs485Topology(id)).extracting(p -> p.get("chain_position")).containsExactly(1,2);
        jdbc.update("insert into ports(device_id,port_id,port_name) values(?,1,'P1') on conflict do nothing",panel.get("device_id"));
        var navigation=(java.util.List<java.util.Map<String,Object>>)portOverview.navigation(null).get("devices");
        assertThat(navigation).anyMatch(row -> panel.get("device_id").equals(row.get("deviceDbId"))
            && Integer.valueOf(2).equals(row.get("panelPosition")) && Integer.valueOf(3).equals(row.get("panelAddress")));
    }

    @Test @WithMockUser(roles="ADMIN")
    void neitherPlacementApiCanOverrideOrClearRegisteredPosition() {
        long id=registerOrder(System.currentTimeMillis()-5000,2,1);
        Long row=(Long)ports.cascade(id).summary().panels().get(1).get("id");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ports.confirm(id,1,
            new com.smartpatch.panel.controller.PanelMonitoringController.Confirmation(row,8)))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class).hasMessageContaining("不允许修改");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ports.place(id,row,
            new com.smartpatch.panel.controller.PanelMonitoringController.Placement(1,8)))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class).hasMessageContaining("不允许修改");
        ports.place(id,row,new com.smartpatch.panel.controller.PanelMonitoringController.Placement(1,null));
        assertThat(ports.cascade(id).summary().panels().get(1)).containsEntry("position",2);
        assertThat(jdbc.queryForObject("select confirmed_position from dtu_panels where id=?",Integer.class,row)).isNull();
    }

    @Test @WithMockUser(roles="VIEWER")
    void panelStatusUpdatesPositionWithoutChangingIdentity() {
        long t=System.currentTimeMillis()-5000;
        long id=registerOrder(t,2,1);
        var before=ports.cascade(id).summary().panels().get(1);
        heartbeat(t+500,3);
        processor.process("线架系统/CUST_001/jumper/GAP27/status","""
            {"msg_id":"jumper31","timestamp":%d,"dtu_id":"GAP27","type":"STATUS",
             "payload":{"panels":[{"panel_id":"PANEL_GAP27_3","position":9,"ports":[]}]}}
            """.formatted(t+1000));
        assertThat(ports.cascade(id).summary().panels().get(1)).containsEntry("position",3);
        assertThat(jdbc.queryForObject("select chain_position from nms_patch_panels where device_id=?",
            Integer.class,before.get("device_id"))).isEqualTo(3);
        registerOrder(t+2000,1,2);
        assertThat(ports.cascade(id).summary().panels().get(0)).containsEntry("position",1)
            .containsEntry("id",before.get("id")).containsEntry("device_id",before.get("device_id"));
    }

    @Test @WithMockUser(roles="VIEWER")
    void statusOnlyAssetKeepsPositionAfterInvalidRegistration() {
        long t=System.currentTimeMillis()-5000;
        long id=registerPanels(t,0);
        heartbeat(t+500,3);
        assertThat(ports.cascade(id).summary().panels().get(0)).containsEntry("position",3);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> processor.process(
            "线架系统/CUST_001/dtu/GAP27/register","""
            {"msg_id":"fraction31","timestamp":%d,"dtu_id":"GAP27","type":"REGISTER",
             "payload":{"network_type":"ethernet","firmware_version":"lab","uptime":2000,
             "panel_count":1,"panels":[{"panel_id":"PANEL_GAP27_3","address":3,"position":1.5}]}}
            """.formatted(t+1000))).hasMessageContaining("position");
        assertThat(ports.cascade(id).summary().panels().get(0)).containsEntry("position",3);
        registerOrder(t+1500,2,1);
        assertThat(ports.cascade(id).summary().panels().get(1)).containsEntry("position",2);
    }

    @Test @WithMockUser(roles="VIEWER")
    @SuppressWarnings("unchecked")
    void sparseReportedPositionsAreAdvisoryAndDoNotInventPanels() {
        long t=System.currentTimeMillis()-8000;
        long id=registerOrder(t,1,2);
        heartbeat(t+1000,3,3);
        heartbeat(t+1100,5,5);
        assertThat(topology.rs485Topology(id)).extracting(p -> p.get("chain_position")).containsExactly(3,5);
        assertThat(jdbc.queryForObject("select register_positions::text from dtu_controllers where id=?",String.class,id))
            .isEqualTo("{1,2}");
        registerOrder(t+500,1,2);
        var result=ports.cascade(id);
        assertThat(result.summary().panels()).extracting(p -> p.get("position")).containsExactly(3,5);
        assertThat(result.summary().online()).isEqualTo(2);
        assertThat(result.warning()).contains("位置数据异常");
        var groups=(java.util.List<java.util.Map<String,Object>>)management.overview("GAP27","CUST_001",null,null,null).get("dtuGroups");
        assertThat(groups.get(0)).containsEntry("positionAbnormal",true);
        var children=(java.util.List<java.util.Map<String,Object>>)groups.get(0).get("panels");
        assertThat(children).extracting(p -> p.get("chainPosition")).containsExactly(3,5);
        cascade.check();
        assertThat(jdbc.queryForList("select id from alerts where merge_key=?","CASCADE:"+id)).isEmpty();
        registerOrder(t+3000,2,1);
        heartbeat(t+2000,3,3);
        assertThat(ports.cascade(id).warning()).isNull();
        var filtered=(java.util.List<java.util.Map<String,Object>>)management.overview("PANEL_GAP27_3","CUST_001",null,null,null).get("dtuGroups");
        assertThat(filtered.get(0)).containsEntry("positionAbnormal",false);
    }

    private long registerAt(long time,int count,int address,int position) {
        processor.process("线架系统/CUST_001/dtu/GAP27/register","""
            {"msg_id":"single%d","timestamp":%d,"dtu_id":"GAP27","type":"REGISTER",
             "payload":{"network_type":"ethernet","firmware_version":"lab","uptime":2000,
             "panel_count":%d,"panels":[{"panel_id":"PANEL_GAP27_%d","address":%d,"position":%d}]}}
            """.formatted(time,time,count,address,address,position));
        return jdbc.queryForObject("select id from dtu_controllers where code='GAP27'",Long.class);
    }

    @Autowired MonitorAlerts alerts;

    @Test void reversedAddressesRecoverLegacyMismatch() {
        long id=registerOrder(System.currentTimeMillis(),2,1);
        alerts.observe("CASCADE:"+id,"DTU_PANEL_MISMATCH",false,"DTU",id,"旧告警","级联地址配置异常",java.util.Map.of());
        cascade.check();
        assertThat(monitoring.cascade(id).orElseThrow().warning()).isNull();
        assertThat(monitoring.load(id).get(0).panels()).extracting(p -> p.get("address")).containsExactly(5,3);
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where merge_key=?",String.class,
            "CASCADE:"+id)).isEqualTo("RECOVERED");
    }

    @Test void duplicatePositionsDoNotCreateOfflineDevices() {
        long id=registerOrder(System.currentTimeMillis(),1,1);
        var result=monitoring.cascade(id).orElseThrow();
        assertThat(result.warning()).contains("重复位置 [1]").doesNotContain("地址");
        assertThat(result.summary().online()).isEqualTo(2);
        assertThat(result.summary().offline()).isZero();
        assertThat(PanelMonitoring.physicalOrder(result.summary())).isEmpty();
    }

    @Test void missingFirstPositionNeverBorrowsAnAddress() {
        long id=registerAt(System.currentTimeMillis(),2,1,2);
        var result=monitoring.cascade(id).orElseThrow();
        assertThat(result.warning()).contains("位置 [1] 注册缺报","应同时离线");
        assertThat(result.summary().panels().get(0)).containsEntry("position",1).containsEntry("id",null)
            .containsEntry("address",null).containsEntry("panel_id",null).containsEntry("device_id",null);
    }

    @Test void ambiguousHistoricalPositionCannotIdentifyMissingAsset() {
        long t=System.currentTimeMillis()-5000;
        long id=registerAt(t,1,3,1);
        registerAt(t+100,1,5,1);
        registerAt(t+200,2,7,2);
        var rows=monitoring.load(id).get(0).panels();
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("position",1).containsEntry("address",null).containsEntry("id",null);
        assertThat(rows.get(1)).containsEntry("position",2).containsEntry("address",7);
    }

    private java.util.Map<String,Object> activeIncident(long id) {
        return jdbc.queryForMap("""
            select id,merge_key,alert_type,severity,title,content,occurrence_count,
                last_payload->'cascadeBoundary'->>'firstAffected' as first_position,
                last_payload->'cascadeBoundary'->>'end' as end_position,
                last_payload->'firstHop'->>'status' as rs485_status
            from alerts where source_type='DTU' and source_id=? and lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
            """,id);
    }

    @Test void missingTailProducesOneLocatedIncidentWithoutInventedIds() {
        long id=registerAt(System.currentTimeMillis(),3,7,1);
        cascade.check();
        cascade.check();
        var incident=activeIncident(id);
        assertThat(incident).containsEntry("alert_type","CASCADE_INTERRUPTED").containsEntry("severity","critical")
            .containsEntry("merge_key","BUS:"+id+":1").containsEntry("first_position","2").containsEntry("end_position","3");
        assertThat(((Number)incident.get("occurrence_count")).intValue()).isEqualTo(1);
        assertThat(incident.get("title").toString()).contains("注册缺报","首个异常 位置 2","连续 2 台离线");
        assertThat(incident.get("content").toString()).contains("最后正常 位置 1 PANEL_GAP27_7","位置 1 至位置 2",
            "下游可能受影响：位置 3","注册缺报位置 [2, 3]").doesNotContain("null","PANEL_GAP27_2","PANEL_GAP27_3");
        assertThat(monitoring.load(id).get(0).panels().subList(1,3))
            .allMatch(row -> incident.get("id").equals(row.get("alert_id")) && !Boolean.TRUE.equals(row.get("can_delete")));
    }

    @Test void shrinkingRegistrationTailUpdatesTheSameIncidentAndRecovers() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,4,1,2,3,4);
        registerPanels(t+1000,4,1);
        cascade.check();
        var first=activeIncident(id);
        assertThat(first.get("content").toString()).contains("首个异常 位置 2 PANEL_GAP27_2","位置 4 PANEL_GAP27_4");
        registerPanels(t+2000,4,1,2);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("id",first.get("id")).containsEntry("first_position","3");
        registerPanels(t+3000,4,1,2,3);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("id",first.get("id")).containsEntry("alert_type","PANEL_OFFLINE")
            .containsEntry("severity","warning").containsEntry("first_position",null);
        registerPanels(t+4000,4,1,2,3,4);
        cascade.check();
        assertThat(jdbc.queryForList("select lifecycle_status from alerts where source_type='DTU' and source_id=?",
            String.class,id)).containsExactly("RECOVERED");
    }

    @Test void aggregateDeficitWaitsForPositiveUpstreamEvidenceThenLocatesTail() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,3,1,2,3);
        summary(t+1000,1,2);
        cascade.check();
        assertThat(jdbc.queryForList("select id from alerts where source_type='DTU' and source_id=?",id)).isEmpty();
        heartbeat(t+1500,1);
        cascade.check();
        var alert=activeIncident(id);
        assertThat(alert).containsEntry("alert_type","CASCADE_INTERRUPTED").containsEntry("severity","critical");
        assertThat(alert.get("content").toString()).contains("在线 1 台，离线 2 台","运行缺报位置 [2, 3]",
            "首个异常 位置 2 PANEL_GAP27_2","下游可能受影响：位置 3 PANEL_GAP27_3").doesNotContain("注册缺报");
        summary(t+2000,3,0);
        heartbeat(t+2500,2);
        heartbeat(t+2600,3);
        cascade.check();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where id=?",String.class,alert.get("id")))
            .isEqualTo("RECOVERED");
    }

    @Test void gapBeforeOnlinePanelCannotEstablishAnInterruptionBoundary() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,4,1,4);
        cascade.check();
        var mismatch=activeIncident(id);
        assertThat(mismatch).containsEntry("alert_type","DTU_PANEL_MISMATCH").containsEntry("first_position",null);
        registerPanels(t+1000,4,1,2);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("alert_type","CASCADE_INTERRUPTED").containsEntry("first_position","3");
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where id=?",String.class,mismatch.get("id")))
            .isEqualTo("RECOVERED");
    }

    @Test void staleUpstreamCannotDuplicateIncidentAndReturningDownstreamChangesDiagnosis() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,3,1);
        cascade.check();
        var incident=activeIncident(id);
        jdbc.update("update dtu_controllers set last_register_at=now()-interval '6 minutes' where id=?",id);
        assertThat(monitoring.load(id).get(0).unknown()).isEqualTo(1);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("id",incident.get("id")).containsEntry("alert_type","CASCADE_INTERRUPTED");
        registerPanels(t+2000,3,1,3);
        cascade.check();
        var mismatch=activeIncident(id);
        assertThat(mismatch).containsEntry("alert_type","DTU_PANEL_MISMATCH");
        assertThat(mismatch.get("content").toString()).contains("级联位置 [2] 注册缺报","应同时离线");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"normal,优先检查首台配线架","error,优先检查 DTU 管理口","busy,优先检查 DTU 轮询"})
    void wholeChainUsesFreshStatusForPriorities(String status,String priority) {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,4,1,2,3,4);
        summary(t+1000,0,4,status);
        cascade.check();
        cascade.check();
        var alert=activeIncident(id);
        assertThat(alert).containsEntry("alert_type","DTU_PORT_OFFLINE").containsEntry("severity","critical")
            .containsEntry("first_position","1").containsEntry("end_position","4").containsEntry("rs485_status",status);
        assertThat(alert.get("content").toString()).contains(priority,"位置 1 PANEL_GAP27_1","下游受影响 3 台",
            "首段线缆","验证管理口","运行缺报 4 台").doesNotContain("硬件损坏");
        assertThat(((Number)alert.get("occurrence_count")).intValue()).isEqualTo(1);
    }

    @Test void emptyRegistrationDoesNotReuseOldBusStateOrInventIdentity() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,0);
        summary(t+1000,0,0,"error");
        registerPanels(t+2000,4);
        cascade.check();
        var alert=activeIncident(id);
        assertThat(alert).containsEntry("alert_type","DTU_PORT_OFFLINE").containsEntry("severity","critical")
            .containsEntry("rs485_status","unknown").containsEntry("first_position","1");
        assertThat(alert.get("title").toString()).contains("全部注册缺报");
        assertThat(alert.get("content").toString()).contains("注册缺报 4 台","状态未知或已过期")
            .doesNotContain("null","PANEL_GAP27_");
        assertThat(monitoring.load(id).get(0).panels()).allMatch(p -> p.get("id")==null
            && !Boolean.TRUE.equals(p.get("can_delete")) && alert.get("id").equals(p.get("alert_id")));
    }

    @Test void singleSilentPanelIncludesPortAndCableInScope() {
        long t=System.currentTimeMillis()-10000;
        long id=registerAt(t,1,7,1);
        summary(t+1000,0,1);
        cascade.check();
        var incident=activeIncident(id);
        assertThat(incident).containsEntry("alert_type","DTU_PORT_OFFLINE").containsEntry("severity","critical");
        assertThat(incident.get("content").toString()).contains("管理口至位置 1 PANEL_GAP27_7","首段线缆","仅下联 1 台")
            .doesNotContain("下游受影响");
    }

    @Test void staleAndPreOutageStatusCannotPrioritizePortFailure() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,2);
        summary(t+1000,0,2,"error");
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("rs485_status","error");
        jdbc.update("update dtu_controllers set panel_summary_ms=panel_summary_ms-300000 where id=?",id);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("rs485_status","unknown");
        jdbc.update("update dtu_controllers set last_outage_at=now()-interval '2 seconds',panel_summary_ms=? where id=?",t,id);
        assertThat(monitoring.load(id).get(0).controller().rs485Status()).isNull();
    }

    @Test void onlinePanelsWithBusErrorWaitForConfirmedNormalStatus() {
        long t=System.currentTimeMillis()-10000;
        long id=registerOrder(t,2,1);
        summary(t+1000,2,0,"error");
        cascade.check();
        var incident=activeIncident(id);
        assertThat(incident).containsEntry("alert_type","RS485_STATUS_ERROR").containsEntry("severity","warning");
        assertThat(incident.get("content").toString()).contains("2 台配线架均在线").doesNotContain("离线");
        jdbc.update("update dtu_controllers set panel_summary_ms=panel_summary_ms-300000 where id=?",id);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("id",incident.get("id"));
        summary(t+2000,2,0);
        cascade.check();
        assertThat(jdbc.queryForObject("select lifecycle_status from alerts where id=?",String.class,incident.get("id")))
            .isEqualTo("RECOVERED");
    }

    @Test void fullOutageAndChangingBoundaryUseOneBusIncident() {
        long t=System.currentTimeMillis()-10000;
        long id=registerPanels(t,4,1,2,3,4);
        registerPanels(t+1000,4,1,2,3);
        cascade.check();
        registerPanels(t+2000,4);
        cascade.check();
        var incident=activeIncident(id);
        assertThat(incident).containsEntry("alert_type","DTU_PORT_OFFLINE");
        registerPanels(t+3000,4,1);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("id",incident.get("id")).containsEntry("alert_type","CASCADE_INTERRUPTED")
            .containsEntry("first_position","2").containsEntry("rs485_status",null);
        registerPanels(t+4000,4,1,2,3);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("id",incident.get("id")).containsEntry("severity","warning");
        registerPanels(t+5000,4,1,2,3,4);
        cascade.check();
        assertThat(jdbc.queryForList("select lifecycle_status from alerts where merge_key=?",String.class,"BUS:"+id+":1"))
            .containsExactly("RECOVERED");
    }

    @Test void invalidPhysicalMappingDoesNotNameAFirstDevice() {
        long t=System.currentTimeMillis()-10000;
        long id=registerOrder(t,1,1);
        summary(t+1000,0,2);
        cascade.check();
        var alert=jdbc.queryForMap("select content,last_payload->>'cascadeBoundary' as boundary from alerts where merge_key=?",
            "BUS:"+id+":1");
        assertThat(alert.get("boundary")).isNull();
        assertThat(alert.get("content").toString()).contains("无法指定首台设备").doesNotContain("PANEL_GAP27_");
    }

    @Test void liveBusEscalatesAndRecoversInPhysicalOrderWithoutSplittingTheIncident() {
        long t=System.currentTimeMillis()-10000;
        long id=registerOrder(t,2,1);
        summary(t+1000,1,1);
        heartbeat(t+1200,5,1);
        cascade.check();
        var incident=activeIncident(id);
        assertThat(incident).containsEntry("alert_type","PANEL_OFFLINE").containsEntry("severity","warning");
        summary(t+2000,0,2,"error");
        cascade.check();
        var outage=activeIncident(id);
        assertThat(outage).containsEntry("id",incident.get("id")).containsEntry("severity","critical")
            .containsEntry("alert_type","DTU_PORT_OFFLINE");
        assertThat(outage.get("content").toString()).contains("位置 1 PANEL_GAP27_5");
        summary(t+3000,1,1);
        heartbeat(t+3200,5,1);
        cascade.check();
        assertThat(activeIncident(id)).containsEntry("id",incident.get("id")).containsEntry("severity","warning")
            .containsEntry("alert_type","PANEL_OFFLINE");
        summary(t+4000,2,0);
        heartbeat(t+4200,3,2);
        cascade.check();
        assertThat(jdbc.queryForList("select lifecycle_status from alerts where source_type='DTU' and source_id=?",
            String.class,id)).containsExactly("RECOVERED");
    }

    @Autowired com.smartpatch.panel.topology.MibController mib;

    @Test @WithMockUser(roles="VIEWER")
    void viewerCannotChangeMibScopeOrReadCustomerDirectory() {
        org.assertj.core.api.Assertions.assertThatThrownBy(()->mib.configure(1L,null,()->"operator"))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(()->mib.customers())
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }
}
