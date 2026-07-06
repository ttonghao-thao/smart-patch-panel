package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.entity.User;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    @GetMapping
    public IPage<User> page(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "10") long size
    ) {
        return userMapper.selectPage(new Page<>(current, size), new QueryWrapper<User>().orderByDesc("id"));
    }

    @GetMapping("/{id}")
    public User findById(@PathVariable Long id) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        return user;
    }

    @PostMapping
    @CacheEvict(value = "dashboard", allEntries = true)
    public User create(@Valid @RequestBody User user) {
        if (!StringUtils.hasText(user.getPassword())) {
            user.setPassword("123456");
        }
        if (!StringUtils.hasText(user.getRole())) {
            user.setRole("ADMIN");
        }
        if (user.getActive() == null) {
            user.setActive(true);
        }
        if (user.getPasswordChangeRequired() == null) {
            user.setPasswordChangeRequired(false);
        }
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        userMapper.insert(user);
        return user;
    }

    @PutMapping("/{id}")
    @CacheEvict(value = "dashboard", allEntries = true)
    public User update(@PathVariable Long id, @RequestBody User request) {
        User existing = findById(id);
        if (StringUtils.hasText(request.getUsername())) {
            existing.setUsername(request.getUsername());
        }
        if (StringUtils.hasText(request.getName())) {
            existing.setName(request.getName());
        }
        if (request.getEmail() != null) {
            existing.setEmail(request.getEmail());
        }
        if (request.getPhone() != null) {
            existing.setPhone(request.getPhone());
        }
        if (StringUtils.hasText(request.getRole())) {
            existing.setRole(request.getRole());
        }
        if (request.getActive() != null) {
            existing.setActive(request.getActive());
        }
        if (StringUtils.hasText(request.getPassword())) {
            existing.setPassword(passwordEncoder.encode(request.getPassword()));
        }
        userMapper.updateById(existing);
        return existing;
    }

    @DeleteMapping("/{id}")
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        int deleted = userMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        return Map.of("deleted", true, "id", id);
    }
}
