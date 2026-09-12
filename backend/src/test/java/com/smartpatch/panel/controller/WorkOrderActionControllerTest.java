package com.smartpatch.panel.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.service.WorkOrderActionService;
import java.security.Principal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WorkOrderActionControllerTest {

    @Test
    void processUsesAuthenticatedPrincipalInsteadOfPayloadOperator() {
        WorkOrderActionService service = mock(WorkOrderActionService.class);
        WorkOrderActionController controller = new WorkOrderActionController(service);
        Principal principal = () -> "signed-in-operator";
        when(service.process(8L, "现场复核", "signed-in-operator")).thenReturn(Map.of("id", 8L));

        Map<String, Object> result = controller.process(
            8L,
            Map.of("operator", "forged-operator", "message", "现场复核"),
            principal
        );

        assertEquals(8L, result.get("id"));
        verify(service).process(8L, "现场复核", "signed-in-operator");
    }

    @Test
    void assignmentKeepsAssigneeAsBusinessInputAndAuditsPrincipal() {
        WorkOrderActionService service = mock(WorkOrderActionService.class);
        WorkOrderActionController controller = new WorkOrderActionController(service);
        Principal principal = () -> "admin-one";
        when(service.assign(9L, "field-user", "admin-one")).thenReturn(Map.of("id", 9L));

        controller.assign(9L, Map.of("assignee", "field-user"), principal);

        verify(service).assign(9L, "field-user", "admin-one");
    }
}
