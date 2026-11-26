package com.cms.common.context;

/**
 * 登录用户上下文（基于 ThreadLocal）。
 *
 * <p>登录拦截器在请求进入时把当前用户ID/名称写入，业务层与自动填充处理器
 * 可在任意位置读取，无需在方法间层层传递；请求结束时必须调用 {@link #clear()}
 * 清理，避免 Tomcat 线程复用导致的用户串号。</p>
 */
public final class UserContext {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();

    private static final ThreadLocal<String> USER_NAME = new ThreadLocal<>();

    private UserContext() {
    }

    /** 写入当前登录用户 */
    public static void set(Long userId, String userName) {
        USER_ID.set(userId);
        USER_NAME.set(userName);
    }

    /** 当前用户ID，未登录返回 null */
    public static Long getUserId() {
        return USER_ID.get();
    }

    /** 当前用户名称，未登录返回 null */
    public static String getUserName() {
        return USER_NAME.get();
    }

    /** 清理线程变量，请求结束时调用 */
    public static void clear() {
        USER_ID.remove();
        USER_NAME.remove();
    }
}
