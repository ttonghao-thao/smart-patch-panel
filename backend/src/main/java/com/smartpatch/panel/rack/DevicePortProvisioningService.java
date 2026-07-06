package com.smartpatch.panel.rack;

import com.smartpatch.panel.model.entity.Device;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DevicePortProvisioningService {

    private final JdbcTemplate jdbcTemplate;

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

    public void provisionMissingPorts(Device device) {
        if (device.getId() == null || device.getModelId() == null) {
            return;
        }
        jdbcTemplate.update(
            """
                insert into ports(device_id, name, port_type, status)
                select ?, template.port_name, template.port_type, 'FREE'
                from device_model_ports template
                where template.model_id = ?
                  and template.visual_role = 'PORT'
                  and not exists (
                    select 1
                    from ports existing
                    where existing.device_id = ?
                      and existing.name = template.port_name
                  )
                """,
            device.getId(),
            device.getModelId(),
            device.getId()
        );
    }
}
