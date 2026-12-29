package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.snmp.NmsSnmpSnapshot;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector.CollectionException;
import com.smartpatch.panel.service.snmp.SnmpMacEntry;
import com.smartpatch.panel.service.snmp.SnmpPortSnapshot;
import com.smartpatch.panel.service.vct.SwitchCliClient;
import com.smartpatch.panel.service.vct.VctJobRecovery;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.cache.type=none", "app.bootstrap-admin.enabled=false", "app.nms.snmp.enabled=false",
    "app.nms.vct.credential-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
@DirtiesContext
@EnabledIfEnvironmentVariable(named = "SPP_OPS_POSTGRES_TEST", matches = "1")
class SppOperationsPostgresTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired SnmpMacScanService scans;
    @Autowired SnmpMacScanWorker worker;
    @Autowired NmsVctService vct;
    @Autowired VctJobRecovery vctRecovery;
    @MockBean NmsSnmpSwitchCollector collector;
    @MockBean SwitchCliClient cli;

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void persistsMixedScanAndTargetedRetryAndKeepsVctExecutionSeparateFromCableFault(org.springframework.boot.test.system.CapturedOutput logs) throws Exception {
        Long zero = device("QA-OPS-ZERO", "192.0.2.10");
        Long retry = device("QA-OPS-RETRY", "192.0.2.11");
        Long retryPort = jdbc.queryForObject("""
            insert into ports(device_id, port_id, port_name, port_type) values (?, 1, 'Gi1/0/1', 'RJ45') returning id
            """, Long.class, retry);
        when(collector.collect(argThat(target -> target != null && target.host().equals("192.0.2.10"))))
            .thenReturn(new NmsSnmpSnapshot("zero", "fixture", null, List.of(), List.of()));
        String failureReason = "SNMP 表读取超时（OID 1.3.6.1.2.1.17.4.3.1.2）";
        when(collector.collect(argThat(target -> target != null && target.host().equals("192.0.2.11"))))
            .thenThrow(new CollectionException(failureReason))
            .thenReturn(new NmsSnmpSnapshot("retry", "fixture", null,
                List.of(new SnmpPortSnapshot(101, "Gi1/0/1", "Gi1/0/1", 6, "UP", "UP", 1000L)),
                List.of(new SnmpMacEntry(101, "02:01:02:03:04:05", 10))));

        Long first = scans.createJob(null, null, List.of(zero, retry), "test").jobId();
        assertThatThrownBy(() -> scans.createJob(null, null, List.of(retry), "test"))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("其他扫描任务");
        worker.execute(first);
        var original = await(() -> scans.job(first), "PARTIAL_FAILED");
        assertThat(original).containsEntry("success_count", 1).containsEntry("failure_count", 1).containsEntry("result_count", 0L);
        var rows = jdbc.queryForList("select * from scan_job_targets where job_id = ? order by id", first);
        Long switchId = jdbc.queryForObject("select id from nms_switches where device_id = ?", Long.class, retry);
        assertThat(rows.get(0)).containsEntry("status", "SUCCESS").containsEntry("mac_count", 0);
        assertThat(rows.get(1)).containsEntry("status", "FAILED").containsEntry("error_code", "COLLECTION_FAILED")
            .containsEntry("error_message", failureReason);
        assertThat(jdbc.queryForMap("select last_poll_diagnostic from nms_switches where id = ?", switchId))
            .containsEntry("last_poll_diagnostic", failureReason);
        assertThatThrownBy(() -> scans.retry(first, List.of((Long) rows.get(0).get("id")), "test"))
            .isInstanceOf(ResponseStatusException.class);

        Long second = scans.retry(first, null, "test").jobId();
        worker.execute(second);
        assertThat(await(() -> scans.job(second), "SUCCESS")).containsEntry("parent_job_id", first).containsEntry("result_count", 1L);
        assertThat(scans.pageResults(second,1,20,null,null,null,null,null,-1L)).containsEntry("total",0L);
        assertThat(scans.pageResults(second,1,20,null,null,null,null,null)).containsEntry("total",1L);
        assertThat(scans.pageResults(second,1,20,null,null,null,null,"192.0.2.11")).containsEntry("total",0L);
        assertThatThrownBy(() -> scans.pageResults(second,1,20,null,null,null,null,"192.0.2.256"))
            .isInstanceOf(ResponseStatusException.class);
        assertThat(scans.job(first)).containsEntry("status", "PARTIAL_FAILED").containsEntry("result_count", 0L);
        assertThat(jdbc.queryForMap("select device_port_id, if_index from scan_results where job_id = ?", second))
            .containsEntry("device_port_id", retryPort).containsEntry("if_index", 101);
        assertThat(jdbc.queryForObject("select count(*) from nms_mac_snapshots where scan_job_id = ?", Long.class, second)).isEqualTo(1);

        assertThat(jdbc.queryForMap("select last_poll_diagnostic from nms_switches where id = ?", switchId))
            .containsEntry("last_poll_diagnostic", null);
        vct.saveCliConfig(switchId, Map.of("vendorProfile", "CISCO_IOS", "username", "test", "password", "fixture-password",
            "hostKeyFingerprint", "SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"), "test");
        assertThatThrownBy(() -> vct.requestManualTestForDevicePort(retryPort, "MANUAL", "test", false))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("可能短暂中断");
        CountDownLatch release = new CountDownLatch(1);
        when(cli.execute(any(), anyList())).thenAnswer(call -> {
            if (!release.await(8, TimeUnit.SECONDS)) throw new IllegalStateException("test release timeout");
            return "Password: fixture-password\nPair A length: 9 meters\nPair A state: Open";
        });
        Long job = (Long) vct.requestManualTestForDevicePort(retryPort, "MANUAL", "test", true).get("id");
        try {
            assertThat(await(() -> vct.job(job), "RUNNING")).containsEntry("device_port_id", retryPort);
            assertThatThrownBy(() -> vct.requestManualTestForDevicePort(retryPort, "MANUAL", "test", true))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("已有");
        } finally {
            release.countDown();
        }
        var result = await(() -> vct.job(job), "COMPLETED");
        assertThat(result).containsEntry("result_status", "FAULT").doesNotContainKeys("raw_result", "result_json");
        assertThat(vct.output(job).get("output").toString()).contains("已脱敏").doesNotContain("fixture-password");

        String sshFailure = "SSH TCP 连接被拒绝，请核对交换机管理地址、服务监听端口与管理网访问策略";
        when(cli.execute(any(), anyList())).thenThrow(new SwitchCliClient.ExecutionFailure(sshFailure,
            new IllegalStateException("raw transport detail")));
        Long failedJob = (Long) vct.requestManualTestForDevicePort(retryPort, "MANUAL", "test", true).get("id");
        assertThat(await(() -> vct.job(failedJob), "FAILED")).containsEntry("error_message", sshFailure);

        assertThat(logs.getAll()).contains("VCT execution failed jobId=" + failedJob, "protocol=SSH", sshFailure,
            "result=FAULT", "faultDistanceMeters=9").doesNotContain("raw transport detail", "fixture-password");
        org.mockito.Mockito.doReturn("% Invalid input secret-cli-echo").when(cli).execute(any(), anyList());
        Long rejected = (Long) vct.requestManualTestForDevicePort(retryPort, "MANUAL", "test", true).get("id");
        assertThat(await(() -> vct.job(rejected), "FAILED")).containsEntry("result_status", "FAILED");
        assertThat(logs.getAll()).contains("VCT result jobId=" + rejected, "交换机拒绝或无法识别 VCT CLI 命令")
            .doesNotContain("secret-cli-echo");

        var telnet = Map.<String, Object>of("vendorProfile", "CISCO_IOS", "username", "ops", "protocol", "TELNET");
        assertThatThrownBy(() -> vct.saveCliConfig(switchId, telnet, "test"))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("切换协议");
        var credentials = new java.util.HashMap<>(telnet);
        credentials.put("password", "new-password");
        vct.saveCliConfig(switchId, credentials, "test");
        assertThat(vct.cliConfig(switchId)).containsEntry("protocol", "TELNET").containsEntry("ssh_port", 23)
            .containsEntry("host_key_fingerprint", null).doesNotContainKeys("encrypted_password", "password");
        org.mockito.Mockito.doReturn("Pair A length: 9 meters\nPair A state: Open").when(cli).execute(any(), anyList());
        Long telnetJob = (Long) vct.requestManualTestForDevicePort(retryPort, "MANUAL", "test", true).get("id");
        assertThat(await(() -> vct.job(telnetJob), "COMPLETED")).containsEntry("execution_mode", "TELNET_CLI");
    }

    @Test
    void interruptedScanAllowsRetryAndInterruptedVctDoesNotReexecute() {
        Long device = device("QA-OPS-RESTART", "192.0.2.12");
        Long scan = scans.createJob(null, null, List.of(device), "test").jobId();
        jdbc.update("update scan_jobs set status = 'RUNNING' where id = ?", scan);
        jdbc.update("update scan_job_targets set status = 'RUNNING', started_at = now() where job_id = ?", scan);
        worker.recoverInterruptedJobs();
        assertThat(scans.job(scan)).containsEntry("status", "UNKNOWN").containsEntry("unknown_count", 1);
        assertThat(scans.retry(scan, null, "test").deviceIds()).containsExactly(device);

        Long vctJob = jdbc.queryForObject("""
            insert into nms_vct_jobs(job_no, trigger_type, status, started_at)
            values ('QA-OPS-INTERRUPTED', 'MANUAL', 'RUNNING', now()) returning id
            """, Long.class);
        vctRecovery.onApplicationReady();
        vctRecovery.recoverAndDispatch();
        assertThat(vct.job(vctJob)).containsEntry("status", "UNKNOWN").containsEntry("result_status", null);
    }

    private Long device(String code, String ip) {
        return jdbc.queryForObject("""
            insert into devices(device_id, device_type, ip_address, snmp_version, snmp_community)
            values (?, 'SWITCH', ?, 'v2c', 'isolated-fixture') returning id
            """, Long.class, code, ip);
    }

    private Map<String, Object> await(Supplier<Map<String, Object>> query, String expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        Map<String, Object> row;
        do {
            row = query.get();
            if (expected.equals(row.get("status"))) return row;
            if (!Set.of("PENDING", "RUNNING").contains(row.get("status"))) break;
            Thread.sleep(50);
        } while (System.nanoTime() < deadline);
        assertThat(row).containsEntry("status", expected);
        return row;
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "SUPER_ADMIN")
    void realBearerTokenFollowsCurrentPermissionsAndCannotTransferToRecreatedAccount() throws Exception {
        var user = new com.smartpatch.panel.model.entity.User();
        user.setUsername("qa-menu");
        user.setRole("ADMIN");
        String insert = """
            insert into app_user(username,password,name,role,menu_paths)
            values (?, 'disabled', 'QA', 'ADMIN', '/info-points') returning id
            """;
        user.setId(jdbc.queryForObject(insert, Long.class, user.getUsername()));
        String token = jwt.generateToken(user);
        try {
            assertThat(menuStatus(token, "GET", "/info-points")).isEqualTo(200);
            assertThat(menuStatus(token, "GET", "/users")).isEqualTo(403);
            assertThat(menuStatus(token, "POST", "/users")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/devices")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/ops-monitor/dtus?view=monitor")).isEqualTo(403);
            for (String endpoint : List.of("/buildings", "/rooms")) {
                assertThat(menuStatus(token, "GET", endpoint)).isEqualTo(403);
                assertThat(menuStatus(token, "GET", endpoint + "/options")).isEqualTo(200);
            }
            assertThat(menuStatus(token, "GET", "/nms/access")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/nms/access?pointId=1")).isEqualTo(200);
            assertThat(menuStatus(token, "GET", "/link-health")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/nms/mib/observations?ip=127.0.0.1")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/nms/mib/port?pointId=1")).isEqualTo(200);
            assertThat(menuStatus(token, "GET", "/link-health?pointId=1&pointId=2")).isEqualTo(403);
            var ticket = tickets.issue(user::getUsername);
            var change = new com.smartpatch.panel.model.entity.User();
            change.setRole("VIEWER");
            accounts.update(user.getId(), change);
            assertThat(menuStatus(token, "GET", "/info-points")).isEqualTo(200);
            for (String method : List.of("POST", "PUT", "PATCH", "DELETE")) {
                assertThat(menuStatus(token, method, "/info-points/1")).isEqualTo(403);
            }
            assertThat(tickets.consume(ticket.ticket())).isNull();
            change.setMenuPaths("/workbench/dtu-monitor,/devices");
            accounts.update(user.getId(), change);
            assertThat(menuStatus(token, "GET", "/info-points")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/info-points/options")).isEqualTo(200);
            assertThat(menuStatus(token, "GET", "/system/mqtt-configs")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/phase2/mqtt-configs")).isEqualTo(403);
            assertThat(menuStatus(token, "GET", "/ops-monitor/customer-options")).isEqualTo(200);
            assertThat(menuStatus(token, "GET", "/ops-monitor/dtus?view=monitor")).isEqualTo(200);
            accounts.delete(user.getId());
            jdbc.queryForObject(insert, Long.class, user.getUsername());
            assertThat(menuStatus(token, "GET", "/auth/me")).isEqualTo(401);
        } finally {
            jdbc.update("delete from app_user where username = ?", user.getUsername());
        }
    }

    @Autowired com.smartpatch.panel.controller.UserController accounts;
    @Autowired com.smartpatch.panel.security.WebSocketTicketService tickets;
    @Autowired org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping requestMappingHandlerMapping;

    @Test
    void registeredBusinessMethodsRejectMissingGrantsAndViewerMutations() {
        var account = new com.smartpatch.panel.model.entity.User();
        var resources = new com.smartpatch.panel.resource.ResourceRegistry().all();
        String allMenus = "/screen,/workbench/dtu-monitor,/building-workbench,/cad-imports,/racks,"
            + "/devices,/ports,/info-points,/nms/topology,/service/commands,/phase2/reports,"
            + "/system/config,/system/basic-data,/system/device-info,/system/firmware-upgrade,/system/help";
        int checked = 0;
        int mutations = 0;
        for (var mapping : requestMappingHandlerMapping.getHandlerMethods().keySet()) {
            for (String pattern : mapping.getPatternValues()) {
                if (!pattern.startsWith("/api/")) continue;
                var paths = pattern.contains("{resource}") ? resources.stream()
                    .filter(r -> pattern.startsWith("/api/" + r.apiGroup() + "/"))
                    .map(r -> pattern.replace("{resource}", r.key())).toList() : List.of(pattern);
                assertThat(paths).as(pattern).isNotEmpty();
                for (String route : paths) {
                    String path = route.substring(4).replaceAll("[{][^/]+[}]", "1");
                    for (var verb : mapping.getMethodsCondition().getMethods()) {
                        String method = verb.name();
                        account.setRole("ADMIN");
                        account.setMenuPaths("");
                        assertThat(com.smartpatch.panel.security.MenuAccess.allows(account, method, path))
                            .as("%s %s", method, path).isFalse();
                        checked++;
                        if (method.equals("GET") || path.equals("/search/global")) continue;
                        // Overlapping write grants must be explicitly reviewed, including aliases.
                        var owners = java.util.Arrays.stream(allMenus.split(",")).filter(menu -> {
                            account.setMenuPaths(menu);
                            return com.smartpatch.panel.security.MenuAccess.allows(account, method, path);
                        }).toList();
                        if (path.matches("/devices/[0-9]+/offline") || path.matches("/info-points/([0-9]+/position|map-marker)")) {
                            assertThat(owners).as(path).hasSize(2);
                        } else {
                            assertThat(owners).as(path).hasSizeLessThanOrEqualTo(1);
                        }
                        account.setRole("VIEWER");
                        account.setMenuPaths(allMenus);
                        assertThat(com.smartpatch.panel.security.MenuAccess.allows(account, method, path))
                            .as("%s %s", method, path).isFalse();
                        mutations++;
                    }
                }
            }
        }
        System.out.printf("Menu policy checked %d method paths, %d non-GET checks%n", checked, mutations);
        assertThat(checked).isGreaterThan(200);
        assertThat(mutations).isGreaterThan(100);
    }

    private int menuStatus(String token, String method, String path) throws Exception {
        var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:" + port + "/api" + path))
            .header("Authorization", "Bearer " + token)
            .method(method, java.net.http.HttpRequest.BodyPublishers.noBody()).build();
        return java.net.http.HttpClient.newHttpClient().send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Autowired PortOverviewEventBroadcaster broadcaster;
    @Autowired com.smartpatch.panel.security.JwtService jwt;

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void disconnectedStreamDoesNotFailHttp(org.springframework.boot.test.system.CapturedOutput logs) throws Exception {
        var user = new com.smartpatch.panel.model.entity.User();
        user.setUsername("qa-sse");
        user.setRole("ADMIN");
        user.setId(jdbc.queryForObject("""
            insert into app_user(username,password,name,role,menu_paths) values (?, 'disabled', 'QA', ?, '/ports') returning id
            """, Long.class, user.getUsername(), user.getRole()));
        try (var client = new java.net.Socket("localhost", port)) {
            client.setSoTimeout(5000);
            client.setSoLinger(true, 0);
            String request = "GET /api/port-overview/events HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer "
                + jwt.generateToken(user) + "\r\nAccept: text/event-stream\r\n\r\n";
            client.getOutputStream().write(request.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            var reader = new java.io.BufferedReader(new java.io.InputStreamReader(client.getInputStream()));
            assertThat(reader.readLine()).contains("200");
            while (!"event:connected".equals(java.util.Objects.requireNonNull(reader.readLine()))) {
                // Read through headers and chunk framing before resetting the connection.
            }
        } finally {
            jdbc.update("delete from app_user where id=?", user.getId());
        }
        for (int i = 0; i < 30 && broadcaster.connectionCount() > 0; i++) {
            broadcaster.broadcast(Map.of("type", "PORT_STATUS"));
            Thread.sleep(50);
        }
        assertThat(broadcaster.connectionCount()).isZero();
        Thread.sleep(300); // Async redispatch runs after send has returned.
        assertThat(logs.getAll()).doesNotContain("HTTP operation failed", "Servlet.service()");
    }
}
