package com.smartpatch.panel.controller;

import com.smartpatch.panel.rack.RackConflictException;
import java.sql.SQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.util.Map;
import org.springframework.http.ResponseEntity;

@RestControllerAdvice
public class BasicDataConstraintAdvice {

    @ExceptionHandler(RackConflictException.class)
    public ResponseEntity<Map<String, String>> conflict(RackConflictException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", error.getReason()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> handle(DataIntegrityViolationException error) {
        Throwable cause = error.getMostSpecificCause();
        if (cause instanceof SQLException sql && "23514".equals(sql.getSQLState())
            && sql.getMessage() != null && sql.getMessage().contains("ERROR: ")) {
            String message = sql.getMessage().substring(sql.getMessage().indexOf("ERROR: ") + 7).split("\\R", 2)[0];
            if (message.startsWith("分类不存在或已停用：") || message.equals("该房间已包含机柜，不能改为普通房间")) {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", message));
            }
        }
        throw error;
    }
}
