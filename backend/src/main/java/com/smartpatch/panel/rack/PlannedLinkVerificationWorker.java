package com.smartpatch.panel.rack;

import com.smartpatch.panel.service.NmsSnmpPollingService;
import com.smartpatch.panel.service.SwitchSnmpBindingService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class PlannedLinkVerificationWorker {

    private final JdbcTemplate jdbcTemplate;
    private final SwitchSnmpBindingService bindingService;
    private final NmsSnmpPollingService snmpPollingService;
    private final PlannedLinkVerificationService verificationService;

    @Async("linkVerificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRequested(PlannedLinkVerificationRequested event) {
        Long linkId = event.plannedLinkId();
        Long nmsSwitchId = null;
        try {
            List<Long> switchDeviceIds = jdbcTemplate.queryForList(
                """
                    select switch_port.device_id
                    from planned_port_links link
                    join ports switch_port on switch_port.id = link.port_a_id
                    where link.id = ? and link.status = 'ACTIVE'
                    """,
                Long.class,
                linkId
            );
            if (switchDeviceIds.size() != 1) {
                verificationService.verify(linkId, "PLAN_CHANGED");
                return;
            }
            nmsSwitchId = bindingService.syncDevice(switchDeviceIds.get(0));
            if (nmsSwitchId != null) {
                snmpPollingService.pollSwitch(nmsSwitchId);
            }
            verificationService.verify(linkId, "PLAN_CHANGED");
        } catch (RuntimeException error) {
            log.warn("Planned link verification failed linkId={}", linkId, error);
            if (nmsSwitchId != null) {
                jdbcTemplate.update(
                    "update nms_switches set online_status = 'OFFLINE', last_poll_time = now(), updated_at = now() where id = ?",
                    nmsSwitchId
                );
            }
            try {
                verificationService.verify(linkId, "SNMP_POLL_FAILED");
            } catch (RuntimeException verificationError) {
                verificationService.recordFailure(linkId, verificationError);
            }
        }
    }
}
