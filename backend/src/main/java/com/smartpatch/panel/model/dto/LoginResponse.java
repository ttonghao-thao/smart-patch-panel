package com.smartpatch.panel.model.dto;

import com.smartpatch.panel.model.entity.User;

public record LoginResponse(String token, User user) {
}
