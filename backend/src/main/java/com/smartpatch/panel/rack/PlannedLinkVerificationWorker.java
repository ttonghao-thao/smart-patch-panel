package com.smartpatch.panel.rack;

import com.smartpatch.panel.service.NmsCommandDispatchService;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class PlannedLinkVerificationWorker {

    private final JdbcTemplate jdbcTemplate;
    private final NmsCommandDispatchService commands;
    private final PlannedLinkVerificationService verification;

    @Async("linkVerificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRequested(PlannedLinkVerificationRequested event) {
        verification.verify(event.plannedLinkId(), "PLAN_CHANGED");
    }

    @Transactional
    public void requestForRack(Long rackId, Long linkId, String operator) {
        List<Map<String, Object>> targets = jdbcTemplate.queryForList(
            """
            select link.port_b_id, is_passive_panel(link.port_b_id) as passive, panel.panel_id, dtu.id as dtu_id, panel.online, dtu.online_status
            from planned_port_links link
            left join ports p on p.id = link.port_b_id
            left join dtu_panels panel on panel.device_id = p.device_id and panel.active
            left join dtu_controllers dtu on dtu.id = panel.dtu_id and not dtu.archived
            where link.id = ? and ? in (link.rack_id,port_rack(link.port_b_id)) and link.status = 'ACTIVE'
            for no key update of link
            """, linkId, rackId);
        if (targets.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "规划链路不存在");
        }
        Map<String, Object> target = targets.get(0);
        if (target.containsKey("port_b_id") && target.get("port_b_id") == null) {
            throw new RackConflictException("直连信息点不支持配线架核验");
        }
        if (Boolean.TRUE.equals(target.get("passive"))) throw new RackConflictException("普通配线架不支持 RFID 核验");
        if (targets.size() != 1 || target.get("dtu_id") == null) {
            throw new RackConflictException("配线架未唯一绑定活动 DTU");
        }
        if (!Boolean.TRUE.equals(target.get("online")) || !"ONLINE".equals(target.get("online_status"))) {
            throw new RackConflictException("DTU 或配线架离线，无法读取端口");
        }
        Long dtuId = ((Number) target.get("dtu_id")).longValue();
        Map<String, Object> command = commands.dispatchDtuCommand(dtuId, "READ_PANEL_STATUS",
            (String) target.get("panel_id"), null, operator);
        verification.awaitPanelStatus(linkId, ((Number) command.get("commandId")).longValue());
    }

    @Scheduled(fixedDelay = 10000)
    public void refreshOutstanding() {
        for (Long id : verification.linksNeedingRefresh()) {
            verification.verify(id, "EVIDENCE_REFRESH");
        }
    }
}
