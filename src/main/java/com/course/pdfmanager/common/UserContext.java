package com.course.pdfmanager.common;

/**
 * 当前请求登录用户上下文（由登录拦截器写入，请求结束后清理）。
 */
public final class UserContext {

    private static final ThreadLocal<SessionUser> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(SessionUser user) {
        HOLDER.set(user);
    }

    public static SessionUser get() {
        SessionUser user = HOLDER.get();
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "未登录或登录已过期");
        }
        return user;
    }

    public static SessionUser getOrNull() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
