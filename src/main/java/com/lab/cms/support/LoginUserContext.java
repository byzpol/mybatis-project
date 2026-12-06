package com.lab.cms.support;

import com.lab.cms.common.constant.LoginUser;

/**
 * 登录用户的线程内后备（供<b>异步任务</b>使用）。
 *
 * <h3>为什么需要它</h3>
 * <p>本工程的"当前用户"来自 {@code RequestContextHolder}（HTTP 请求线程）。
 * 异步导出任务跑在线程池里，<b>没有请求上下文</b>，于是：
 * <ul>
 *   <li>{@code DataScopeAspect} 拿不到用户 → 数据权限退化；</li>
 *   <li>{@code AuditMetaObjectHandler} 拿不到用户 → 审计字段写 0。</li>
 * </ul>
 * 若不处理，异步导出的结果会比同步导出<b>多出</b>别人的数据 —— 这是很危险的偏差。
 *
 * <h3>做法</h3>
 * <p>任务开始前把"发起人快照"放进这个 ThreadLocal，结束（finally）清掉。
 * {@code CurrentUserArgumentResolver#getCurrentUser()} 先看这里、再看请求上下文 ——
 * 这样异步链路复用的仍是同一套权限判定代码，不存在"两套数据权限逻辑"。
 *
 * <h3>⚠️ 三条纪律</h3>
 * <ol>
 *   <li>只在<b>异步任务</b>里 set，绝不在 Controller/Service 里 set（否则可能被用来伪造身份）；</li>
 *   <li>必须 try/finally 清，线程池复用会导致身份串号；</li>
 *   <li>放进去的是"快照"：任务执行期间该用户的角色/部门变了，仍按快照执行 ——
 *       这样一次导出内部的数据范围是稳定的（不会导到一半范围变了）。</li>
 * </ol>
 */
public final class LoginUserContext {

    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    private LoginUserContext() {
    }

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    public static LoginUser get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
