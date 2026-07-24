package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.entity.User;
import com.smartpatch.panel.security.UserPrincipal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

class UserControllerTest {

    @Test
    void superAdminCreatesOrdinaryAdminWithInitialPasswordChangeRequired() {
        UserMapper userMapper = mock(UserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        UserController controller = new UserController(userMapper, passwordEncoder);
        when(passwordEncoder.encode("123456")).thenReturn("encoded");
        User request = new User();
        request.setUsername("operator-admin");
        request.setName("运维管理员");

        User created = controller.create(request);

        assertThat(created.getRole()).isEqualTo("ADMIN");
        assertThat(created.getPassword()).isEqualTo("encoded");
        assertThat(created.getPasswordChangeRequired()).isTrue();
        assertThat(created.getActive()).isTrue();
        verify(userMapper).insert(created);
    }

    @Test
    void fixedAdminAccountCannotBeDeleted() {
        UserMapper userMapper = mock(UserMapper.class);
        UserController controller = new UserController(userMapper, mock(PasswordEncoder.class));
        User admin = new User();
        admin.setId(1L);
        admin.setUsername("admin");
        when(userMapper.selectById(1L)).thenReturn(admin);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class, () -> controller.delete(1L));

        assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(exception.getReason()).isEqualTo("超级管理员账号 admin 不可删除");
    }

    @Test
    void superAdminCarriesAllCurrentRoleAuthorities() {
        User admin = new User();
        admin.setUsername("admin");
        admin.setRole("SUPER_ADMIN");
        admin.setActive(true);

        List<String> authorities = new UserPrincipal(admin).getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .toList();

        assertThat(authorities).containsExactly("ROLE_SUPER_ADMIN", "ROLE_ADMIN", "ROLE_OPERATOR");
    }

    @Test
    void onlySuperAdminCanMutateUsers() throws Exception {
        assertThat(UserController.class.getMethod("create", User.class).getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasRole('SUPER_ADMIN')");
        assertThat(UserController.class.getMethod("update", Long.class, User.class).getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasRole('SUPER_ADMIN')");
        assertThat(UserController.class.getMethod("delete", Long.class).getAnnotation(PreAuthorize.class).value())
            .isEqualTo("hasRole('SUPER_ADMIN')");
    }
}
