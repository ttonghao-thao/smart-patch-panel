package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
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
    @Autowired JdbcTemplate jdbc;
    @Autowired PanelMonitoring monitoring;

    @Autowired com.smartpatch.panel.mqtt.MqttMessageProcessor processor;

    @Test void missingRegisterEntryAndDelayedStatusCannotRemoveOwnership() {
        long t=System.currentTimeMillis()-5000;
        String topic="线架系统/CUST_001/dtu/MONTST/register";
        String register="""
            {"msg_id":"reg%d","timestamp":%d,"dtu_id":"MONTST","type":"REGISTER",
            "payload":{"network_type":"ethernet","firmware_version":"lab","uptime":2000,
            "panel_count":%d,"panels":[%s]}}
            """;
        processor.process(topic,register.formatted(1,t,1,"""
            {"panel_id":"MONP01","address":1,"position":1}
            """));
        Long id=jdbc.queryForObject("select id from dtu_controllers where code='MONTST'",Long.class);
        jdbc.update("insert into dtu_management_ports values (?,2)",id);
        jdbc.update("update dtu_panels set management_port=2,confirmed_position=1 where dtu_id=?",id);
        String status="""
            {"msg_id":"s%d","timestamp":%d,"dtu_id":"MONTST","type":"STATUS",
            "payload":{"panel_id":"MONP01","address":1,"position":1,"online":%s,"last_poll_time":%d,"ports":[]}}
            """;
        String path="线架系统/CUST_001/patchpanel/MONTST/MONP01/status";
        processor.process(path,status.formatted(1,t+500,true,t));
        assertThat(monitoring.load(id).get(0).state()).isEqualTo("ONLINE");
        processor.process(path,status.formatted(2,t+2000,false,t));
        processor.process(topic,register.formatted(2,t+2500,0,""));
        processor.process(path,status.formatted(3,t+1000,true,t+1000));
        var bus=monitoring.load(id).get(0);
        assertThat(bus.state()).isEqualTo("OFFLINE");
        assertThat(bus.port()).isEqualTo(2);
        assertThat(bus.panels()).hasSize(1);
        assertThat(bus.panels().get(0)).containsEntry("confirmed_position",1);
        assertThat(jdbc.queryForObject("select round(extract(epoch from last_success_at)*1000) from dtu_panels where dtu_id=?",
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
        assertThat(monitoring.load(id)).extracting(PanelMonitoring.Bus::state).containsExactly("OFFLINE","EMPTY");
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
        assertThat(bus.panels().get(0)).containsEntry("confirmed_position",1).containsEntry("panel_id","P-LAB");
    }

    @Autowired CascadeMonitor cascade;

    @Test void oneCascadeAlertSurvivesMissingSamplesAndRecoversOnHeartbeat() {
        Long id=jdbc.queryForObject("""
            insert into dtu_controllers(code,name,customer_id,online_status)
            values('LAB-CASCADE','Lab','CUST_001','ONLINE') returning id
            """,Long.class);
        jdbc.update("insert into dtu_management_ports values (?,1)",id);
        jdbc.update("""
            insert into dtu_panels(dtu_id,panel_id,address,identity_key,management_port,confirmed_position,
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
}
