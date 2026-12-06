package com.lab.cms.common.context;

import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.config.CurrentUserArgumentResolver;

/**
 * 当前登录用户的统一访问入口（对外形似 B 的 {@code UserContext}）。
 *
 * <h2>⚠️ 这里<b>没有</b> ThreadLocal —— 这是本类最要紧的一条</h2>
 * <p>B 的原实现用 {@code ThreadLocal<LoginUser>}，由过滤器 set、请求结束 clear。
 * 那个写法在合并工程里<b>不能照搬</b>，原因写在 {@link LoginUser} 的类注释里：
 * <blockquote>
 * 不允许各业务域自行创建 UserContext / CurrentUserHolder / ThreadLocal&lt;User&gt;
 * 之类的"当前用户"载体 …… ThreadLocal 在异步/线程池场景下会串数据
 * （A 用户的请求拿到 B 用户的身份），是非常危险的一类 bug
 * </blockquote>
 *
 * <p>所以本类<b>不持有任何状态</b>，每次调用都转手给
 * {@link CurrentUserArgumentResolver#getCurrentUser()}。那个方法已经按优先级做了两件事：
 * <ol>
 *   <li>先看 {@code support.LoginUserContext} 的线程内快照 —— 异步导出任务用它带着身份跑；</li>
 *   <li>没有快照就走 {@code RequestContextHolder} → {@code HttpSession} 取真正的登录用户。</li>
 * </ol>
 *
 * <p><b>收益</b>：全项目"当前用户是谁"仍然只有一条取数链路（Session），
 * 既没有第二份状态，也就不存在"忘记 clear 导致串号"的可能。
 * 异步线程里请求上下文为空 → 返回 null → 调用方明确处理，而不是拿到别人的身份。
 *
 * <h2>为什么还要这个类存在</h2>
 * <p>纯粹为了让 B 的代码<b>一行不用改</b>就能编译 —— B 的主代码里有 12+ 处
 * {@code UserContext.getUserId()} / {@code getUserName()}（审批人、留痕、申请人）。
 * 若改成"方法参数层层透传"，B 的 Service/Impl 签名要全改，违背"B 尽量不大改"的约束。
 * 这里用一层薄适配（Facade）换掉那批改动，语义等价、风险更低。
 *
 * <p>⚠️ 只给"已经在请求线程里"的代码用。若在自建线程池里调用，必须先把
 * {@link LoginUser} 快照塞进 {@code support.LoginUserContext}，否则拿到 null。
 */
public final class UserContext {

    private UserContext() {
    }

    /**
     * 取当前登录用户；未登录 / 不在请求线程中返回 {@code null}。
     */
    public static LoginUser get() {
        return CurrentUserArgumentResolver.getCurrentUser();
    }

    /**
     * 取当前用户 ID；取不到返回 {@code null}（不抛异常）。
     */
    public static Long getUserId() {
        LoginUser user = get();
        return user == null ? null : user.getUserId();
    }

    /**
     * 取当前用户 ID，取不到直接抛 401。
     * <p>用于"没有登录态就绝对不该继续"的场景（如审批、留痕写入）。
     */
    public static Long requireUserId() {
        Long userId = getUserId();
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "请先登录");
        }
        return userId;
    }

    /**
     * 取当前用户的登录名；取不到返回 {@code null}。
     */
    public static String getUserName() {
        LoginUser user = get();
        return user == null ? null : user.getUsername();
    }

    /**
     * 取当前用户的显示昵称；昵称为空时回退到登录名。
     * <p>用于审批人、操作人这类"冗余存一份姓名"的字段。
     */
    public static String getNickname() {
        LoginUser user = get();
        if (user == null) {
            return null;
        }
        String nickname = user.getNickname();
        return (nickname == null || nickname.isEmpty()) ? user.getUsername() : nickname;
    }
}
