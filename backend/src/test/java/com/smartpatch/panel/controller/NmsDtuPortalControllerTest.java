package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartpatch.panel.mqtt.MqttClientConfigService;
import com.smartpatch.panel.service.DtuFirmwarePackageService;
import com.smartpatch.panel.service.NmsCommandDispatchService;
import com.smartpatch.panel.service.NmsTopologyService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

class NmsDtuPortalControllerTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsTopologyService topologyService = org.mockito.Mockito.mock(NmsTopologyService.class);
    private final NmsCommandDispatchService commandDispatchService = org.mockito.Mockito.mock(NmsCommandDispatchService.class);
    private final MqttClientConfigService mqttClientConfigService = org.mockito.Mockito.mock(MqttClientConfigService.class);
    private final DtuFirmwarePackageService firmwarePackageService = org.mockito.Mockito.mock(DtuFirmwarePackageService.class);
    private final NmsDtuPortalController controller = new NmsDtuPortalController(
        jdbcTemplate,
        topologyService,
        commandDispatchService,
        mqttClientConfigService,
        firmwarePackageService,
        new ObjectMapper()
    );

    @Test
    void bindLocationStoresRackAndUPositionThenReturnsDerivedLocation() {
        when(jdbcTemplate.queryForMap(any(String.class), eq(3L))).thenReturn(Map.of(
            "rack_id", 3L,
            "rack_code", "RACK-001",
            "rack_name", "核心机柜",
            "capacity_u", 42
        ));
        when(jdbcTemplate.update("update dtu_controllers set rack_id = ?, u_position = ?, updated_at = now() where id = ?", 3L, 12, 9L))
            .thenReturn(1);
        when(jdbcTemplate.queryForMap(any(String.class), eq(9L))).thenReturn(Map.of(
            "id", 9L,
            "code", "DTU-001",
            "building_name", "研发楼",
            "floor_name", "1F 办公区",
            "room_name", "弱电间",
            "rack_name", "核心机柜",
            "u_position", 12,
            "display_location", "研发楼｜1F 办公区｜103 / 弱电间｜RACK-001 / 核心机柜｜U12"
        ));

        Map<String, Object> result = controller.bindLocation(9L, Map.of("rackId", 3L, "uPosition", 12));

        verify(jdbcTemplate).update("update dtu_controllers set rack_id = ?, u_position = ?, updated_at = now() where id = ?", 3L, 12, 9L);
        assertThat(result.get("display_location")).isEqualTo("研发楼｜1F 办公区｜103 / 弱电间｜RACK-001 / 核心机柜｜U12");
    }

    @Test
    void otaUpgradeDispatchesStandardMqttCommand() throws Exception {
        String checksum = "A".repeat(64);
        when(commandDispatchService.dispatchDtuCommand(eq(9L), eq("OTA_UPGRADE"), eq("dtu"), any(), eq("operator")))
            .thenReturn(Map.of("commandNo", "NMS-OTA-001"));

        Map<String, Object> result = controller.otaUpgrade(9L, Map.of(
            "firmwareUrl", "https://nms.example.com/uploads/firmware/dtu-v1.2.3.bin",
            "firmwareVersion", "v1.2.3",
            "fileSize", 1024,
            "checksum", checksum,
            "checksumType", "SHA256",
            "forceUpgrade", true
        ));

        ArgumentCaptor<ObjectNode> paramsCaptor = ArgumentCaptor.forClass(ObjectNode.class);
        verify(commandDispatchService).dispatchDtuCommand(eq(9L), eq("OTA_UPGRADE"), eq("dtu"), paramsCaptor.capture(), eq("operator"));
        assertThat(paramsCaptor.getValue().get("firmware_url").asText()).isEqualTo("https://nms.example.com/uploads/firmware/dtu-v1.2.3.bin");
        assertThat(paramsCaptor.getValue().get("firmware_version").asText()).isEqualTo("v1.2.3");
        assertThat(paramsCaptor.getValue().get("file_size").asLong()).isEqualTo(1024L);
        assertThat(paramsCaptor.getValue().get("checksum").asText()).isEqualTo(checksum);
        assertThat(paramsCaptor.getValue().get("checksum_type").asText()).isEqualTo("SHA256");
        assertThat(paramsCaptor.getValue().get("force_upgrade").asBoolean()).isTrue();
        assertThat(result.get("commandNo")).isEqualTo("NMS-OTA-001");
    }

    @Test
    void rejectsInvalidOtaChecksumBeforePublishing() {
        assertThatThrownBy(() -> controller.otaUpgrade(9L, Map.of(
            "firmwareUrl", "https://nms.example.com/uploads/firmware/dtu-v1.2.3.bin",
            "firmwareVersion", "v1.2.3",
            "fileSize", 1024,
            "checksum", "ABCDEF",
            "checksumType", "SHA256",
            "forceUpgrade", false
        ))).isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
            assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(exception.getReason()).contains("64 位");
        });
        verify(commandDispatchService, never()).dispatchDtuCommand(eq(9L), eq("OTA_UPGRADE"), eq("dtu"), any(), eq("operator"));
    }

    @Test
    void firmwareMutationsRequireAdministratorRole() throws Exception {
        assertThat(NmsDtuPortalController.class.getMethod(
            "uploadFirmware", MultipartFile.class, String.class, HttpServletRequest.class
        ).getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
        assertThat(NmsDtuPortalController.class.getMethod(
            "otaUpgrade", Long.class, Map.class
        ).getAnnotation(PreAuthorize.class).value()).isEqualTo("hasAnyRole('SUPER_ADMIN','ADMIN')");
    }

    @Test
    void statusRecordsScopeMqttHistoryByCustomerAndDtuId() {
        when(jdbcTemplate.queryForMap("select code, customer_id from dtu_controllers where id = ?", 9L))
            .thenReturn(Map.of("code", "DTU_001", "customer_id", "CUST_A"));
        when(jdbcTemplate.queryForList(any(String.class), eq("DTU_001"), eq("%/dtu/DTU_001/status"), eq("CUST_A"), eq(50)))
            .thenReturn(java.util.List.of(Map.of("msg_id", "hbt-1")));

        Map<String, Object> result = controller.statusRecords(9L, 50);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sqlCaptor.capture(), eq("DTU_001"), eq("%/dtu/DTU_001/status"), eq("CUST_A"), eq(50));
        assertThat(sqlCaptor.getValue()).contains("and customer_id = ?");
        assertThat(result.get("records")).isEqualTo(java.util.List.of(Map.of("msg_id", "hbt-1")));
    }

    @Test
    void updatesCustomDtu() {
        when(jdbcTemplate.queryForObject(
            "select record_source from dtu_controllers where id = ?",
            String.class,
            9L
        )).thenReturn("CUSTOM");
        when(mqttClientConfigService.isCustomerAllowed("CUST_A")).thenReturn(true);
        when(jdbcTemplate.update(any(String.class), eq("核心 DTU"), eq("192.168.1.10"), eq("CUST_A"), eq("自定义设备"), eq(9L)))
            .thenReturn(1);
        when(jdbcTemplate.queryForMap(any(String.class), eq(9L))).thenReturn(Map.of(
            "id", 9L,
            "code", "DTU-001",
            "name", "核心 DTU",
            "record_source", "CUSTOM"
        ));

        Map<String, Object> result = controller.update(9L, Map.of(
            "name", "核心 DTU",
            "ipAddress", "192.168.1.10",
            "customerId", "CUST_A",
            "remark", "自定义设备"
        ));

        assertThat(result.get("record_source")).isEqualTo("CUSTOM");
        verify(jdbcTemplate).update(any(String.class), eq("核心 DTU"), eq("192.168.1.10"), eq("CUST_A"), eq("自定义设备"), eq(9L));
    }

    @Test
    void rejectsUpdateForDtuSynchronizedByDiscovery() {
        when(jdbcTemplate.queryForObject(
            "select record_source from dtu_controllers where id = ?",
            String.class,
            9L
        )).thenReturn("DISCOVERED");

        assertThatThrownBy(() -> controller.update(9L, Map.of()))
            .isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
                assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(exception.getReason()).contains("7.14");
            });
    }

    @Test
    void rejectsDeleteForDtuSynchronizedByDiscovery() {
        when(jdbcTemplate.queryForObject(
            "select record_source from dtu_controllers where id = ?",
            String.class,
            9L
        )).thenReturn("DISCOVERED");

        assertThatThrownBy(() -> controller.delete(9L))
            .isInstanceOfSatisfying(ResponseStatusException.class, exception ->
                assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT)
            );
        verify(jdbcTemplate, never()).update("delete from dtu_controllers where id = ? and record_source = 'CUSTOM'", 9L);
    }
}
