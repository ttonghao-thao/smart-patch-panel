package com.smartpatch.panel.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Date;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = {
    NmsSwitchPortalController.class, ScanController.class, NmsMacMonitorController.class, NmsVctController.class,
    SwitchObservationController.class, LinkHealthController.class
})
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class SwitchOperationErrorAdvice {

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, Object>> rejected(ResponseStatusException failure, HttpServletRequest request) {
        HttpStatus status = HttpStatus.valueOf(failure.getStatusCode().value());
        String message = failure.getReason() == null ? "交换机运维请求未完成，请检查操作条件" : failure.getReason();
        return response(status, message, request);
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Map<String, Object>> databaseFailure(DataAccessException failure, HttpServletRequest request) {
        log.warn("Switch operation database failure method={} path={} type={}",
            request.getMethod(), request.getRequestURI(), failure.getClass().getSimpleName());
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "运维数据读取或保存失败，请管理员检查后台服务日志", request);
    }

    private ResponseEntity<Map<String, Object>> response(HttpStatus status, String message, HttpServletRequest request) {
        return ResponseEntity.status(status).body(Map.of(
            "timestamp", new Date(), "status", status.value(), "error", status.getReasonPhrase(),
            "path", request.getRequestURI(), "message", message
        ));
    }
}
