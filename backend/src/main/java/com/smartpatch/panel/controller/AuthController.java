package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.dto.ChangePasswordRequest;
import com.smartpatch.panel.model.dto.LoginRequest;
import com.smartpatch.panel.model.dto.LoginResponse;
import com.smartpatch.panel.model.entity.User;
import com.smartpatch.panel.security.JwtService;
import com.smartpatch.panel.security.CustomUserDetailsService;
import com.smartpatch.panel.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final CustomUserDetailsService userDetailsService;

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        authenticationManager.authenticate(
            new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword())
        );
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUsername, request.getUsername()));
        return new LoginResponse(jwtService.generateToken(user), user);
    }

    @GetMapping("/me")
    public User me(@AuthenticationPrincipal UserPrincipal principal) {
        return principal.getUser();
    }

    @PostMapping("/change-password")
    public User changePassword(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody ChangePasswordRequest request
    ) {
        User user = userMapper.selectById(principal.getUser().getId());
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Old password is incorrect");
        }
        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setPasswordChangeRequired(false);
        // A concurrent menu or role change must survive a self-service password change.
        User credentials = new User();
        credentials.setId(user.getId());
        credentials.setPassword(user.getPassword());
        credentials.setPasswordChangeRequired(false);
        userMapper.updateById(credentials);
        userDetailsService.evict(user.getUsername());
        return user;
    }
}
