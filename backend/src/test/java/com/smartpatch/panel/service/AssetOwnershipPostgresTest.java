package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smartpatch.panel.controller.DeviceController;
import com.smartpatch.panel.controller.DeviceModelManagementController;
import com.smartpatch.panel.controller.DeviceTemplateActionController;
import com.smartpatch.panel.controller.ResourceValidationAdvice;
import com.smartpatch.panel.resource.GenericCrudService;
import com.smartpatch.panel.model.entity.Device;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.cache.type=none", "app.bootstrap-admin.enabled=false", "app.nms.snmp.enabled=false"})
@EnabledIfEnvironmentVariable(named = "SPP_OPS_POSTGRES_TEST", matches = "1")
@Transactional
class AssetOwnershipPostgresTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired DeviceController controller;
    @Autowired DeviceManagementService management;
    @Autowired PortOverviewService ports;
    @Autowired NmsMacMonitoringService mac;

    @Autowired DeviceModelManagementService models;
    @Autowired GenericCrudService crud;
    @Autowired DeviceTemplateActionController templates;
    @Autowired DeviceModelManagementController modelController;

    private Map<String, Object> draft(boolean rfid, String medium) {
        long brand = id("insert into device_brands(code,name) values('MEDIUM','测试品牌')");
        return models.createDraft(Map.of("brand_id", brand, "device_category", "ELECTRONIC_PATCH_PANEL",
            "supports_rfid", rfid, "panel_medium", medium, "model_code", "TEST-MEDIUM", "port_count", 1, "u_height", 1));
    }

    private Map<String, Object> configuration(Map<String, Object> model, String type) {
        var payload = new java.util.LinkedHashMap<>(model);
        payload.put("expectedVersion", model.get("version"));
        payload.put("panel_image_url", "/uploads/device-panels/panel-test.png");
        payload.put("ports", List.of(Map.of("port_name", "P1", "port_type", type, "port_order", 1,
            "xRatio", .1, "yRatio", .1, "widthRatio", .1, "heightRatio", .1)));
        return payload;
    }

    @ParameterizedTest
    @CsvSource({"true,COPPER,RJ45", "false,COPPER,RJ45", "true,FIBER,LC", "false,FIBER,SC"})
    void completesPanelModelsAndLimitsOperationalSelection(boolean rfid, String medium, String type) {
        var model = draft(rfid, medium);
        long modelId = ((Number) model.get("id")).longValue();
        var payload = configuration(model, type);
        payload.remove("panel_medium");
        var saved = models.saveConfiguration(modelId, payload);
        assertThat(saved).containsEntry("configuration_status", "READY").containsEntry("panel_medium", medium)
            .containsEntry("device_category", rfid ? "ELECTRONIC_PATCH_PANEL" : "PASSIVE_PATCH_PANEL");
        assertThat(crud.page("phase2", "device-models", 1, 20, "TEST-MEDIUM").get("total"))
            .isEqualTo("COPPER".equals(medium) ? 1L : 0L);
    }

    @Test
    void rejectsPanelOptionsForOtherTypesAndWrongOpticalPorts() {
        var model = draft(false, "FIBER");
        long modelId = ((Number) model.get("id")).longValue();
        var config = configuration(model, "RJ45");
        config.put("device_category", "SWITCH");
        assertThatThrownBy(() -> models.saveConfiguration(modelId, config)).hasMessageContaining("仅配线架");
        for (String wrong : List.of("SFP", "RJ45")) {
            assertThatThrownBy(() -> models.saveConfiguration(modelId, configuration(model, wrong)))
                .hasMessageContaining("光纤接口");
        }
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void blocksOpticalModelForDtuAndLegacyDeviceBinding() {
        var model = draft(true, "FIBER");
        long modelId = ((Number) model.get("id")).longValue();
        models.saveConfiguration(modelId, configuration(model, "LC"));
        long parent = device("MED-DTU", "DTU");
        owner(parent);
        assertThatThrownBy(() -> management.setPanelModel(parent, modelId)).hasMessageContaining("不能绑定 DTU");
        assertThatThrownBy(() -> templates.applyToDevice(modelId, parent)).hasMessageContaining("光纤配线架");
        assertThat(jdbc.queryForObject("select default_panel_model_id from dtu_controllers where device_id=?", Long.class, parent)).isNull();
    }

    @Test
    void protectsDtuDefaultEvenBeforeFirstPanelIsReported() {
        var model = draft(true, "COPPER");
        long modelId = ((Number) model.get("id")).longValue();
        long controllerId = owner(device("MED-DTU", "DTU"));
        jdbc.update("update dtu_controllers set default_panel_model_id=? where id=?", modelId, controllerId);
        var config = configuration(model, "RJ45");
        config.put("supports_rfid", false);
        assertThatThrownBy(() -> models.saveConfiguration(modelId, config)).hasMessageContaining("DTU 已使用");
        config.put("supports_rfid", true);
        config.put("panel_medium", "FIBER");
        assertThatThrownBy(() -> models.saveConfiguration(modelId, config)).hasMessageContaining("DTU 已使用");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void rejectsOpticalAssetCreationAndDatabaseBinding() {
        var model = draft(false, "FIBER");
        long modelId = ((Number) model.get("id")).longValue();
        models.saveConfiguration(modelId, configuration(model, "LC"));
        var device = new Device();
        device.setDeviceId("TEST-FIBER");
        device.setModelId(modelId);
        assertThatThrownBy(() -> controller.create(device)).hasMessageContaining("光纤配线架");
        assertThatThrownBy(() -> jdbc.update("""
            insert into devices(device_id, device_type, model_id) values('TEST-FIBER','PASSIVE_PATCH_PANEL',?)
            """, modelId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void protectsPassiveAssetsAndRejectsOpticalPortsInCopperTemplates() {
        var model = draft(false, "COPPER");
        long modelId = ((Number) model.get("id")).longValue();
        assertThatThrownBy(() -> templates.replacePorts(modelId, configuration(model, "LC")))
            .hasMessageContaining("铜缆接口");
        assertThatThrownBy(() -> models.saveConfiguration(modelId, configuration(model, "LC")))
            .hasMessageContaining("铜缆接口");
        jdbc.update("insert into devices(device_id, device_type, model_id) values ('TEST-PP','PASSIVE_PATCH_PANEL',?)", modelId);
        var config = configuration(model, "RJ45");
        config.put("supports_rfid", true);
        assertThatThrownBy(() -> models.saveConfiguration(modelId, config)).hasMessageContaining("DTU 已使用");
        assertThatThrownBy(() -> templates.deleteTemplate(modelId)).hasMessageContaining("不能删除");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void returnsPanelRejectionReasonsToOperators() throws Exception {
        var model = draft(false, "FIBER");
        long modelId = ((Number) model.get("id")).longValue();
        models.saveConfiguration(modelId, configuration(model, "SC"));
        var mvc = MockMvcBuilders.standaloneSetup(controller, modelController)
            .setControllerAdvice(new ResourceValidationAdvice()).build();
        mvc.perform(post("/api/devices").contentType(MediaType.APPLICATION_JSON).content("""
            {"modelId":%d,"deviceId":"QA-FIBER"}
            """.formatted(modelId)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("光纤配线架暂仅支持型号配置，不能用于设备建档"));
        mvc.perform(post("/api/device-model-management/models").contentType(MediaType.APPLICATION_JSON).content("""
            {"brand_id":%s,"model_code":"QA-BAD","device_category":"SWITCH","supports_rfid":false}
            """.formatted(model.get("brand_id"))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("仅配线架型号可配置 RFID 和传输介质"));
    }

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql + " returning id", Long.class, args);
    }

    private long device(String code, String type) {
        return id("insert into devices(device_id,device_type,source_type,customer_id) values(?,?,'MQTT','lab')", code, type);
    }

    private long owner(long asset) {
        return id("""
            insert into dtu_controllers(device_id,code,name,customer_id,online_status)
            select id,device_id,device_id,'lab','ONLINE' from devices where id=?
            """, asset);
    }

    private long panel(long dtu, long asset, boolean active) {
        return id("""
            insert into dtu_panels(dtu_id,device_id,panel_id,address,identity_key,active)
            values(?,?,'reported',1,?,?)
            """, dtu, asset, dtu + ":1", active);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @SuppressWarnings("unchecked")
    void legacyOfflineAssetIsVisibleAndRemovableWithoutDeletingItsOnlineOwner() {
        long parent = device("LAB-DTU", "DTU");
        long dtu = owner(parent);
        long asset = device("LAB-PANEL", "ELECTRONIC_PATCH_PANEL");
        panel(dtu, asset, false);
        jdbc.update("insert into ports(device_id,port_id,port_name) values(?,1,'P1'),(?,1,'BUS')", asset, parent);
        long other = id("insert into devices(device_id,device_type) values('LAB-CABLE','CABLE_MANAGER')");
        var result = management.overview(null, "lab", null, null, "OFFLINE");
        assertThat((List<?>) result.get("orphanPanels")).isEmpty();
        var groups = (List<Map<String, Object>>) result.get("dtuGroups");
        assertThat(groups).hasSize(1);
        var children = (List<Map<String, Object>>) groups.get(0).get("panels");
        assertThat(children.get(0)).containsEntry("runtimeStatus", "OFFLINE").containsEntry("parentDtuDeviceId", "LAB-DTU");
        var navigation = (List<Map<String, Object>>) ports.navigation(null).get("devices");
        assertThat(navigation).noneMatch(row -> row.get("deviceDbId").equals(parent))
            .anyMatch(row -> row.get("deviceDbId").equals(asset) && "OFFLINE".equals(row.get("panelCommunication"))
                && "LAB-DTU".equals(row.get("dtuCode")))
            .anyMatch(row -> row.get("deviceDbId").equals(other) && row.get("portCount").equals(0));
        assertThat(controller.deleteOffline(asset)).containsEntry("deletedPanels", 1);
        assertThat(jdbc.queryForObject("select count(*) from devices where id in (?,?)", Integer.class, parent, asset)).isOne();
        assertThat(jdbc.queryForObject("select count(*) from ports where device_id=?", Integer.class, asset)).isZero();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void cascadeSkipsTransferredAssetsAndIncludesUnreachableChildren() {
        long parent = device("LAB-A", "DTU");
        long first = owner(parent);
        long second = owner(device("LAB-B", "DTU"));
        long moved = device("LAB-MOVED", "ELECTRONIC_PATCH_PANEL");
        long previous = panel(first, moved, true);
        jdbc.update("update dtu_panels set active=false where id=?", previous);
        panel(second, moved, true);
        long child = device("LAB-CHILD", "ELECTRONIC_PATCH_PANEL");
        jdbc.update("""
            insert into dtu_panels(dtu_id,device_id,panel_id,address,identity_key)
            values(?,?,'other',2,?)
            """, first, child, first + ":2");
        jdbc.update("update dtu_controllers set online_status='OFFLINE' where id=?", first);
        assertThat(controller.deleteOffline(parent)).containsEntry("deletedPanels", 1);
        assertThat(jdbc.queryForList("select id from devices where id in (?,?,?)", Long.class, parent, child, moved))
            .containsExactly(moved);
        assertThat(jdbc.queryForObject("select dtu_id from panel_asset_ownership where device_id=?", Long.class, moved)).isEqualTo(second);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void refusesOnlineDtuAndUnconfirmedPanel() {
        long parent = device("LAB-DTU", "DTU");
        long asset = device("LAB-PANEL", "ELECTRONIC_PATCH_PANEL");
        panel(owner(parent), asset, true);
        assertThatThrownBy(() -> controller.deleteOffline(parent)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.deleteOffline(asset)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void conflictingOwnersBlockCascadeEvenWhenOneRecordLacksAddress() {
        long parent = device("LAB-A", "DTU");
        long first = owner(parent);
        long second = owner(device("LAB-B", "DTU"));
        long shared = device("LAB-SHARED", "ELECTRONIC_PATCH_PANEL");
        panel(first, shared, true);
        long duplicate = panel(second, shared, true);
        jdbc.update("update dtu_panels set address=null where id=?", duplicate);
        jdbc.update("update dtu_controllers set online_status='OFFLINE' where id=?", first);
        assertThatThrownBy(() -> controller.deleteOffline(parent)).isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("归属不明确");
        assertThat(jdbc.queryForObject("select count(*) from devices where id in (?,?)", Integer.class, shared, parent)).isEqualTo(2);
    }

    @Test
    @WithMockUser(roles = "VIEWER")
    void viewerIsDeniedBeforeLookup() {
        assertThatThrownBy(() -> controller.deleteOffline(1L)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void legacyMacReferencesAndNewLocationSnapshotSurviveIndependentLossOfLinks() {
        long asset = id("insert into devices(device_id,device_type) values('LAB-S','SWITCH')");
        long port = id("insert into ports(device_id,port_id,port_name) values(?,1,'Gi1')", asset);
        long sw = id("insert into nms_switches(device_id,switch_code,switch_name,mgmt_ip) values(?,'LAB-S','Lab','192.0.2.7')", asset);
        long sp = id("insert into nms_switch_ports(switch_id,device_port_id,if_index) values(?,?,1)", sw, port);
        long point = id("insert into info_points(code,name) values('LAB-IP','Lab')");
        long event = id("""
            insert into nms_mac_events(switch_port_id,event_type,mac_address,detail_json)
            values(?,'MAC_CHANGE','02:00:00:00:00:01',jsonb_build_object('info_point_id',?))
            """, sp, point);
        var snapshot = jdbc.queryForObject("select detail_json::text from nms_mac_events where id=?", String.class, event);
        jdbc.update("update nms_mac_events set detail_json=jsonb_build_object('info_point_id',?) where id=?", point, event);
        assertThat(mac.event(event)).containsEntry("port_name", "Gi1").containsEntry("switch_name", "Lab")
            .containsEntry("info_point_code", "LAB-IP");
        assertThat(mac.pageEvents(null, null, null, sw, port, null, null, 1, 20)).containsEntry("total", 1L);
        long room = id("insert into rooms(code,name,classification_code) values('LAB-W','Lab','WIRING')");
        long rack = id("insert into racks(room_id,code,name) values(?,'LAB-R','Lab')", room);
        long peer = id("insert into ports(device_id,port_id,port_name) values(?,1,'P1')",
            device("LAB-PEER", "ELECTRONIC_PATCH_PANEL"));
        long link = id("insert into planned_port_links(rack_id,port_a_id,port_b_id,info_point_id) values(?,?,?,?)",
            rack, port, peer, point);
        jdbc.update("update nms_mac_events set switch_port_id=null,detail_json=jsonb_build_object('planned_link_id',?) where id=?", link, event);
        assertThat(mac.event(event)).containsEntry("switch_id", sw).containsEntry("device_port_id", port)
            .containsEntry("info_point_code", "LAB-IP");
        jdbc.update("delete from planned_port_links where id=?", link);
        jdbc.update("update nms_mac_events set detail_json=jsonb_build_object('observed_at',now()::timestamp) where id=?", event);
        String observed = """
            insert into nms_mac_snapshots(switch_id,device_port_id,mac_address,snapshot_time)
            values(?,?,'02:00:00:00:00:01',now())
            """;
        jdbc.update(observed, sw, port);
        assertThat(mac.event(event)).containsEntry("switch_id", sw).containsEntry("device_port_id", port);
        jdbc.update(observed, sw, port);
        assertThat(mac.event(event)).containsEntry("switch_id", null).containsEntry("device_port_id", null);
        jdbc.update("update nms_mac_events set detail_json=?::jsonb where id=?", snapshot, event);
        jdbc.update("delete from nms_switches where id=?", sw);
        jdbc.update("delete from info_points where id=?", point);
        assertThat(mac.event(event)).containsEntry("port_name", "Gi1").containsEntry("switch_name", "Lab")
            .containsEntry("info_point_code", "LAB-IP").containsEntry("switch_id", null).containsEntry("info_point_id", null);
    }
}
