package com.smartpatch.panel.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.dto.ChangePasswordRequest;
import com.smartpatch.panel.model.entity.User;
import com.smartpatch.panel.security.CustomUserDetailsService;
import com.smartpatch.panel.security.JwtService;
import com.smartpatch.panel.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthControllerTest {

    @Test
    void changePasswordEvictsCachedUserAfterSuccessfulUpdate() {
        UserMapper userMapper = mock(UserMapper.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        CustomUserDetailsService userDetailsService = mock(CustomUserDetailsService.class);
        AuthController controller = new AuthController(
            mock(AuthenticationManager.class),
            mock(JwtService.class),
            userMapper,
            passwordEncoder,
            userDetailsService
        );
        User user = new User();
        user.setId(1L);
        user.setUsername("admin");
        user.setPassword("old-hash");
        user.setPasswordChangeRequired(true);
        when(userMapper.selectById(1L)).thenReturn(user);
        when(passwordEncoder.matches("old-password", "old-hash")).thenReturn(true);
        when(passwordEncoder.encode("new-password")).thenReturn("new-hash");
        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setOldPassword("old-password");
        request.setNewPassword("new-password");

        User changed = controller.changePassword(new UserPrincipal(user), request);

        assertThat(changed.getPassword()).isEqualTo("new-hash");
        assertThat(changed.getPasswordChangeRequired()).isFalse();
        verify(userMapper).updateById(org.mockito.ArgumentMatchers.<User>argThat(update ->
            update.getId().equals(1L) && update.getPassword().equals("new-hash")
                && Boolean.FALSE.equals(update.getPasswordChangeRequired())
                && update.getMenuPaths() == null && update.getRole() == null));
        verify(userDetailsService).evict("admin");
    }
}
