package com.smartpatch.panel.config;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class DefaultDataInitializer implements CommandLineRunner {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final BootstrapAdminProperties bootstrapAdminProperties;

    @Override
    public void run(String... args) {
        if (!bootstrapAdminProperties.isEnabled()) {
            return;
        }
        Long count = userMapper.selectCount(new QueryWrapper<User>().apply("lower(username) = {0}", "admin"));
        if (count != null && count > 0) {
            return;
        }

        User admin = new User();
        admin.setUsername("admin");
        admin.setPassword(passwordEncoder.encode(bootstrapAdminProperties.requiredPassword()));
        admin.setName("系统管理员");
        admin.setRole("SUPER_ADMIN");
        admin.setActive(true);
        admin.setPasswordChangeRequired(bootstrapAdminProperties.isPasswordChangeRequired());
        userMapper.insert(admin);
    }
}
