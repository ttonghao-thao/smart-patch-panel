package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.entity.User;
import com.smartpatch.panel.security.CustomUserDetailsService;
import com.smartpatch.panel.security.MenuAccess;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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
    private final CustomUserDetailsService userDetailsService;

    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public IPage<User> page(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "10") long size
    ) {
        return userMapper.selectPage(new Page<>(current, size), new QueryWrapper<User>().orderByDesc("id"));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public User findById(@PathVariable Long id) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        return user;
    }

    @PostMapping
    @CacheEvict(value = "dashboard", allEntries = true)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public User create(@Valid @RequestBody User user) {
        user.setUsername(user.getUsername().trim());
        user.setName(user.getName().trim());
        if ("admin".equalsIgnoreCase(user.getUsername())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "超级管理员账号 admin 已由系统固定创建");
        }
        if (!StringUtils.hasText(user.getPassword())) {
            user.setPassword("123456");
        }
        user.setRole(managedRole(user.getRole()));
        user.setMenuPaths(MenuAccess.validate(user.getMenuPaths()));
        user.setId(null);
        if (user.getActive() == null) {
            user.setActive(true);
        }
        user.setPasswordChangeRequired(true);
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        try {
            userMapper.insert(user);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已存在", ex);
        }
        userDetailsService.evict(user.getUsername());
        return user;
    }

    private String managedRole(String role) {
        if ("ADMIN".equals(role) || "VIEWER".equals(role)) {
            return role;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "角色仅允许普通管理员或只读用户");
    }

    @PutMapping("/{id}")
    @CacheEvict(value = "dashboard", allEntries = true)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public User update(@PathVariable Long id, @RequestBody User request) {
        User existing = findById(id);
        String previousUsername = existing.getUsername();
        boolean superAdmin = "admin".equalsIgnoreCase(existing.getUsername());
        if (!superAdmin && StringUtils.hasText(request.getUsername())) {
            if ("admin".equalsIgnoreCase(request.getUsername().trim())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名 admin 仅用于超级管理员");
            }
            existing.setUsername(request.getUsername().trim());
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
        if (superAdmin) {
            existing.setRole("SUPER_ADMIN");
        } else if (StringUtils.hasText(request.getRole())) {
            existing.setRole(managedRole(request.getRole()));
        }
        if (!superAdmin && request.getMenuPaths() != null) {
            existing.setMenuPaths(MenuAccess.validate(request.getMenuPaths()));
        }
        if (!superAdmin && request.getActive() != null) {
            existing.setActive(request.getActive());
        }
        if (StringUtils.hasText(request.getPassword())) {
            existing.setPassword(passwordEncoder.encode(request.getPassword()));
            existing.setPasswordChangeRequired(true);
        }
        try {
            userMapper.updateById(existing);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已存在", ex);
        }
        userDetailsService.evict(previousUsername);
        if (!previousUsername.equals(existing.getUsername())) {
            userDetailsService.evict(existing.getUsername());
        }
        return existing;
    }

    @DeleteMapping("/{id}")
    @CacheEvict(value = "dashboard", allEntries = true)
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public Map<String, Object> delete(@PathVariable Long id) {
        User existing = findById(id);
        if ("admin".equalsIgnoreCase(existing.getUsername())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "超级管理员账号 admin 不可删除");
        }
        int deleted = userMapper.deleteById(id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        userDetailsService.evict(existing.getUsername());
        return Map.of("deleted", true, "id", id);
    }
}
