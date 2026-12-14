package com.course.pdfmanager.service;

import com.course.pdfmanager.common.SessionUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 轻量会话令牌存储：登录签发 UUID 令牌，服务端内存校验，超时自动失效。
 * 重启服务后令牌失效，符合课程设计"本地会话缓存"的取舍。
 */
@Component
public class TokenStore {

    private final Map<String, SessionUser> sessions = new ConcurrentHashMap<>();

    @Value("${app.session.timeout-minutes:30}")
    private long timeoutMinutes;

    public String create(SessionUser user) {
        return create(user, timeoutMinutes);
    }

    /**
     * 签发会话令牌；同一账号仅保留一个有效会话（需求 3f）。
     */
    public String create(SessionUser user, long minutes) {
        removeByUser(user.getUserId());
        String token = UUID.randomUUID().toString().replace("-", "");
        user.setToken(token);
        user.setExpireAt(LocalDateTime.now().plusMinutes(Math.max(1, minutes)));
        sessions.put(token, user);
        return token;
    }

    /** 使某用户的全部旧令牌失效（单点登录与禁用账号时使用）。 */
    public void removeByUser(Integer userId) {
        if (userId == null) {
            return;
        }
        sessions.entrySet().removeIf(entry -> userId.equals(entry.getValue().getUserId()));
    }


    public SessionUser get(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        SessionUser user = sessions.get(token);
        if (user == null) {
            return null;
        }
        if (user.getExpireAt() != null && user.getExpireAt().isBefore(LocalDateTime.now())) {
            sessions.remove(token);
            return null;
        }
        return user;
    }

    public void remove(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }
}
