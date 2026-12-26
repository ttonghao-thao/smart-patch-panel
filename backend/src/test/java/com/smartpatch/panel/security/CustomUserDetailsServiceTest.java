package com.smartpatch.panel.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.entity.User;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

class CustomUserDetailsServiceTest {

    @Test
    void reusesUserWithinTtlAndReloadsAfterExplicitEviction() {
        UserMapper userMapper = mock(UserMapper.class);
        when(userMapper.selectOne(any())).thenReturn(user("admin"));
        CustomUserDetailsService service = new CustomUserDetailsService(userMapper, event -> {}, Duration.ofSeconds(15));

        UserDetails first = service.loadUserByUsername("admin");
        UserDetails cached = service.loadUserByUsername("admin");

        assertThat(cached).isSameAs(first);
        verify(userMapper).selectOne(any());

        service.evict("admin");
        UserDetails reloaded = service.loadUserByUsername("admin");

        assertThat(reloaded).isNotSameAs(first);
        verify(userMapper, times(2)).selectOne(any());
    }

    @Test
    void zeroTtlDisablesReuse() {
        UserMapper userMapper = mock(UserMapper.class);
        when(userMapper.selectOne(any())).thenReturn(user("admin"));
        CustomUserDetailsService service = new CustomUserDetailsService(userMapper, event -> {}, Duration.ZERO);

        service.loadUserByUsername("admin");
        service.loadUserByUsername("admin");

        verify(userMapper, times(2)).selectOne(any());
    }

    @Test
    void concurrentMissesShareOneDatabaseLoad() throws Exception {
        UserMapper userMapper = mock(UserMapper.class);
        CountDownLatch queryStarted = new CountDownLatch(1);
        CountDownLatch releaseQuery = new CountDownLatch(1);
        when(userMapper.selectOne(any())).thenAnswer(invocation -> {
            queryStarted.countDown();
            assertThat(releaseQuery.await(5, TimeUnit.SECONDS)).isTrue();
            return user("admin");
        });
        CustomUserDetailsService service = new CustomUserDetailsService(userMapper, event -> {}, Duration.ofSeconds(15));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<UserDetails> first = executor.submit(() -> service.loadUserByUsername("admin"));
            assertThat(queryStarted.await(5, TimeUnit.SECONDS)).isTrue();
            Future<UserDetails> second = executor.submit(() -> service.loadUserByUsername("admin"));
            releaseQuery.countDown();

            assertThat(second.get(5, TimeUnit.SECONDS)).isSameAs(first.get(5, TimeUnit.SECONDS));
            verify(userMapper).selectOne(any());
        } finally {
            releaseQuery.countDown();
            executor.shutdownNow();
        }
    }

    private User user(String username) {
        User user = new User();
        user.setUsername(username);
        user.setPassword("encoded");
        user.setRole("SUPER_ADMIN");
        user.setActive(true);
        return user;
    }
}
