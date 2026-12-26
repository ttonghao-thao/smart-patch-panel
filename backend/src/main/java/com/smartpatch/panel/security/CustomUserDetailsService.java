package com.smartpatch.panel.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.smartpatch.panel.mapper.UserMapper;
import com.smartpatch.panel.model.entity.User;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final ApplicationEventPublisher events;
    private final UserMapper userMapper;
    private final long cacheTtlNanos;
    private final ConcurrentMap<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public CustomUserDetailsService(
        UserMapper userMapper,
        ApplicationEventPublisher events,
        @Value("${app.security.user-cache-ttl:15s}") Duration cacheTtl
    ) {
        this.userMapper = userMapper;
        this.events = events;
        this.cacheTtlNanos = Math.max(0L, cacheTtl.toNanos());
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        long now = System.nanoTime();
        CacheEntry cached = cache.get(username);
        if (isValid(cached, now)) {
            return cached.principal();
        }
        synchronized (cache) {
            now = System.nanoTime();
            cached = cache.get(username);
            if (isValid(cached, now)) {
                return cached.principal();
            }
            UserPrincipal principal = loadPrincipal(username);
            if (cacheTtlNanos > 0) {
                cache.put(username, new CacheEntry(principal, now + cacheTtlNanos));
            }
            return principal;
        }
    }

    public void evict(String username) {
        if (username != null && !username.isBlank()) {
            synchronized (cache) {
                cache.remove(username);
            }
            events.publishEvent(new AccountChanged(username));
        }
    }

    private UserPrincipal loadPrincipal(String username) {
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (user == null) {
            throw new UsernameNotFoundException("User not found: " + username);
        }
        return new UserPrincipal(user);
    }

    private boolean isValid(CacheEntry entry, long now) {
        return entry != null && now - entry.expiresAtNanos() < 0;
    }

    private record CacheEntry(UserPrincipal principal, long expiresAtNanos) {
    }
}
