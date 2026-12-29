package com.smartpatch.panel.rack;

import com.smartpatch.panel.model.entity.Device;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DevicePortProvisioningService {

    public static final Set<String> PORT_PURPOSES = Set.of(
        "BUSINESS", "MANAGEMENT", "CONSOLE", "CONTROL", "POWER", "OTHER", "UNKNOWN");

    private final JdbcTemplate jdbcTemplate;

    public Set<String> compatiblePanelInterfaces(String medium) {
        return Set.copyOf(jdbcTemplate.queryForList("""
            select code from port_types where interface_category = ? and ? = any(string_to_array(media, ','))
            """, String.class, medium, medium));
    }

    public void provisionPortsForModel(Long modelId) {
        if (modelId == null) {
            return;
        }
        List<Long> deviceIds = jdbcTemplate.queryForList(
            "select id from devices where model_id = ? order by id",
            Long.class,
            modelId
        );
        for (Long deviceId : deviceIds) {
            Device device = new Device();
            device.setId(deviceId);
            device.setModelId(modelId);
            provisionMissingPorts(device);
        }
    }

    @Transactional
    public void provisionMissingPorts(Device device) {
        if ("CABLE_MANAGER".equals(device.getDeviceType()) || device.getId() == null || device.getModelId() == null) {
            return;
        }
        jdbcTemplate.update(
            """
                update ports
                set model_port_id = null, purpose_overridden = false
                where device_id = ?
                  and model_port_id is not null
                  and model_port_id not in (
                    select id from device_model_ports where model_id = ? and visual_role = 'PORT'
                  )
                """,
            device.getId(),
            device.getModelId()
        );
        List<TemplatePort> templates = jdbcTemplate.query(
            """
                select id, port_name, port_type, port_purpose, port_order
                from device_model_ports
                where model_id = ? and visual_role = 'PORT'
                order by row_no, port_order, id
                """,
            (resultSet, rowNum) -> new TemplatePort(
                resultSet.getLong("id"),
                resultSet.getString("port_name"),
                resultSet.getString("port_type"),
                resultSet.getString("port_purpose"),
                resultSet.getInt("port_order")
            ),
            device.getModelId()
        );
        List<ExistingPort> existing = new ArrayList<>(jdbcTemplate.query(
            "select id, port_id, port_name, model_port_id from ports where device_id = ? order by port_id, id",
            (resultSet, rowNum) -> new ExistingPort(
                resultSet.getLong("id"),
                resultSet.getInt("port_id"),
                resultSet.getString("port_name"),
                resultSet.getObject("model_port_id", Long.class)
            ),
            device.getId()
        ));
        List<PortAssignment> assignments = new ArrayList<>();
        for (TemplatePort template : templates) {
            ExistingPort matched = removeMatch(existing, template);
            if (matched == null) {
                matched = removeFirstUnlinked(existing);
            }
            assignments.add(new PortAssignment(template, matched));
        }

        // Temporarily remove changing rows from the per-device business-port unique key.
        // This keeps the physical port row ID stable even when two model ports exchange order.
        for (PortAssignment assignment : assignments) {
            ExistingPort matched = assignment.existing();
            if (matched != null && matched.portId() != assignment.template().order()) {
                jdbcTemplate.update("update ports set device_id = null where id = ?", matched.id());
            }
        }
        for (PortAssignment assignment : assignments) {
            TemplatePort template = assignment.template();
            ExistingPort matched = assignment.existing();
            if (matched == null) {
                jdbcTemplate.update(
                    "insert into ports(device_id, model_port_id, port_id, port_name, port_type, port_purpose, status) values (?, ?, ?, ?, ?, ?, 'FREE')",
                    device.getId(),
                    template.id(),
                    template.order(),
                    template.name(),
                    template.type(),
                    template.purpose()
                );
            } else {
                jdbcTemplate.update(
                    """
                        update ports set device_id = ?, model_port_id = ?, port_id = ?, port_name = ?, port_type = ?,
                            port_purpose = case when purpose_overridden then port_purpose else ? end,
                            updated_at = now() where id = ?
                        """,
                    device.getId(),
                    template.id(),
                    template.order(),
                    template.name(),
                    template.type(),
                    template.purpose(),
                    matched.id()
                );
            }
        }
    }

    private ExistingPort removeMatch(List<ExistingPort> existing, TemplatePort template) {
        for (int index = 0; index < existing.size(); index++) {
            ExistingPort candidate = existing.get(index);
            if (template.id().equals(candidate.modelPortId()) || normalize(template.name()).equals(normalize(candidate.name()))) {
                return existing.remove(index);
            }
        }
        return null;
    }

    private ExistingPort removeFirstUnlinked(List<ExistingPort> existing) {
        for (int index = 0; index < existing.size(); index++) {
            if (existing.get(index).modelPortId() == null) {
                return existing.remove(index);
            }
        }
        return null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private record TemplatePort(Long id, String name, String type, String purpose, int order) {
    }

    private record ExistingPort(Long id, int portId, String name, Long modelPortId) {
    }

    private record PortAssignment(TemplatePort template, ExistingPort existing) {
    }
}
