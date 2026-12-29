package com.smartpatch.panel.controller;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = {
    CampusController.class, BuildingController.class, DeviceController.class,
    DeviceModelManagementController.class, DeviceTemplateActionController.class
})
public class ResourceValidationAdvice {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, Object>> rejected(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of(
            "status", e.getStatusCode().value(), "message", e.getReason() == null ? "操作未完成" : e.getReason()));
    }
}
