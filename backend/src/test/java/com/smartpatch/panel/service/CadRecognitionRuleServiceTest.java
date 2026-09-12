package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class CadRecognitionRuleServiceTest {

    private final JdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final NmsOperationAuditService auditService = org.mockito.Mockito.mock(NmsOperationAuditService.class);
    private final CadRecognitionRuleService service = new CadRecognitionRuleService(jdbcTemplate, auditService);

    @Test
    void createsNormalizedBuildingRule() {
        when(jdbcTemplate.queryForObject("select exists(select 1 from buildings where id = ?)", Boolean.class, 3L)).thenReturn(true);
        when(jdbcTemplate.queryForObject(contains("insert into cad_recognition_rules"), eq(Long.class), eq(3L), eq("WL-#"), eq("DATA"), eq(true), eq("admin"))).thenReturn(9L);
        when(jdbcTemplate.queryForList(contains("from cad_recognition_rules where id = ?"), eq(9L)))
            .thenReturn(List.of(Map.of("id", 9L, "buildingId", 3L, "sourcePattern", "WL-#", "serviceType", "DATA", "enabled", true)));

        Map<String, Object> result = service.create(Map.of(
            "buildingId", 3,
            "sourcePattern", "wl-#",
            "serviceType", "data"
        ), "admin");

        assertThat(result).containsEntry("sourcePattern", "WL-#");
        verify(auditService).log(eq("admin"), eq("CAD_RECOGNITION_RULE_CREATE"), eq("BUILDING"), eq(3L), eq(result), eq("SUCCESS"), eq("CAD识别规则已创建"));
    }

    @Test
    void rejectsPatternWithoutExactlyOneNumericPlaceholder() {
        when(jdbcTemplate.queryForObject("select exists(select 1 from buildings where id = ?)", Boolean.class, 3L)).thenReturn(true);

        assertThatThrownBy(() -> service.create(Map.of(
            "buildingId", 3,
            "sourcePattern", "WL##",
            "serviceType", "DATA"
        ), "admin"))
            .isInstanceOf(ResponseStatusException.class)
            .extracting(error -> ((ResponseStatusException) error).getStatusCode())
            .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
