package com.smartpatch.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.smartpatch.panel.config.OperationFailureFilter;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.snmp4j.CommandResponderEvent;
import org.snmp4j.MessageDispatcher;
import org.snmp4j.PDU;
import org.snmp4j.smi.UdpAddress;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.smi.OID;
import org.snmp4j.smi.OctetString;
import org.snmp4j.smi.VariableBinding;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;

@ExtendWith(OutputCaptureExtension.class)
class OperationFailureLogTest {
    private final OperationFailureFilter filter = new OperationFailureFilter();
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/jobs/private-id");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test void handledFailurePreservesResponseAndUsesRoute(CapturedOutput output) throws Exception {
        var resolvers = new ArrayList<HandlerExceptionResolver>();
        filter.extendHandlerExceptionResolvers(resolvers);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/jobs/{id}");
        request.setQueryString("token=private-query");
        filter.doFilter(request, response, (req, res) -> {
            var error = new ResponseStatusException(HttpStatus.CONFLICT, "任务正在执行");
            assertThat(resolvers.get(0).resolveException(request, response, null, error)).isNull();
            response.sendError(409, "original");
        });
        assertThat(response.getErrorMessage()).isEqualTo("original");
        assertThat(output.getAll()).contains("route=/api/jobs/{id}", "status=409", "任务正在执行", "ResponseStatusException")
            .doesNotContain("private-id", "private-query");
    }

    @Test void escapedSqlExceptionKeepsCauseWithoutValues(CapturedOutput output) {
        var error = new IllegalStateException("raw-password", new SQLException("raw-statement", "23505"));
        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> { throw error; })).isSameAs(error);
        assertThat(output.getAll()).contains("IllegalStateException", "SQLException", "sqlState=23505", "OperationFailureLogTest.java")
            .doesNotContain("raw-password", "raw-statement");
    }

    @Test void securityDenialAndSuccess(CapturedOutput output) throws Exception {
        filter.doFilter(request, response, (req, res) -> response.setStatus(202));
        assertThat(output.getAll()).doesNotContain("HTTP operation failed");
        filter.doFilter(request, response, (req, res) -> response.setStatus(403));
        assertThat(output.getAll()).contains("status=403").doesNotContain("private-id");
    }

    @Test void communityRejectionDoesNotLogEitherSecret(CapturedOutput output) {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq("192.0.2.1"))).thenReturn(java.util.List.of(
            Map.of("id", 1L, "version", "v2c", "snmp_community", "stored-key")));
        var receiver = new SwitchTrapReceiver(jdbc, null, null);
        receiver.record("192.0.2.1", "v2c", "wire-key".getBytes(), TrapDecoder.parse(packet(), Map.of()));
        assertThat(output.getAll()).contains("community-mismatch", "192.0.2.1").doesNotContain("stored-key", "wire-key");
    }

    @Test void deviceErrorLoggedBeforePersistenceFailure(CapturedOutput output) throws Exception {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq("192.0.2.1"))).thenReturn(java.util.List.of(
            Map.of("id", 7L, "version", "v2c", "snmp_community", "stored-key")));
        var receiver = new SwitchTrapReceiver(jdbc, new TransactionTemplate(mock(PlatformTransactionManager.class)),
            new com.fasterxml.jackson.databind.ObjectMapper());
        receiver.bind = "127.0.0.1";
        receiver.rate = 10;
        when(jdbc.queryForList(contains("update switch_traps"), eq(Long.class), any(Object[].class)))
            .thenThrow(new IllegalStateException("database unavailable"));
        var event = new CommandResponderEvent<>(mock(MessageDispatcher.class), null, new UdpAddress("192.0.2.1/162"),
            SnmpConstants.version2c, 2, "stored-key".getBytes(), 1, null, packet(), 65535, null);
        try {
            receiver.processPdu(event);
            org.awaitility.Awaitility.await().untilAsserted(() ->
                assertThat(output.getAll()).contains("Trap transaction failed", "IllegalStateException"));
            assertThat(receiver.status()).containsEntry("failed", 1L);
            assertThat(output.getAll()).contains("switchId=7", "AUTHENTICATION_FAILURE", "errorStatus=5", "errorIndex=2",
                "errorOid=1.3.6.1.2.1.1.5.0").doesNotContain("stored-key", "sensitive-binding", "database unavailable");
        } finally {
            receiver.close();
        }
    }

    private PDU packet() {
        var pdu = new PDU();
        pdu.setType(PDU.TRAP);
        pdu.setErrorStatus(5);
        pdu.setErrorIndex(2);
        pdu.add(new VariableBinding(SnmpConstants.snmpTrapOID, new OID("1.3.6.1.6.3.1.1.5.5")));
        pdu.add(new VariableBinding(new OID("1.3.6.1.2.1.1.5.0"), new OctetString("sensitive-binding")));
        return pdu;
    }
}
