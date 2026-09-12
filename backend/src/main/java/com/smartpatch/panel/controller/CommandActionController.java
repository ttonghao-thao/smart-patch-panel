package com.smartpatch.panel.controller;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/commands")
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','OPERATOR')")
public class CommandActionController {

    @PostMapping("/{id}/run")
    public Map<String, Object> run(@PathVariable Long id) {
        throw retiredAction();
    }

    @PostMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id) {
        throw retiredAction();
    }

    private ResponseStatusException retiredAction() {
        return new ResponseStatusException(
            HttpStatus.GONE,
            "通用指令执行入口已停用，请通过控制接口测试或对应业务入口下发并跟踪指令"
        );
    }
}
