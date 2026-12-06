package com.lab.cms.support;

/**
 * 数据权限上下文（ThreadLocal）。
 *
 * <h3>为什么必须 clear</h3>
 * <p>Tomcat 的线程是复用的（线程池）。若某次请求设置了上下文却没有清掉，
 * 下一个复用到这个线程的请求会读到<b>上一个用户的部门范围</b> ——
 * 这类越权极难复现，也极难排查，是典型的"偶发看到别人数据"的根因。
 * 因此 {@code DataScopeAspect} 用 try/finally 保证无论如何都 clear。
 */
public final class DataScopeContext {

    private static final ThreadLocal<DataScopeCondition> HOLDER = new ThreadLocal<>();

    private DataScopeContext() {
    }

    public static void set(DataScopeCondition condition) {
        HOLDER.set(condition);
    }

    /** 取当前上下文；未设置返回 null（表示不限制） */
    public static DataScopeCondition get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
