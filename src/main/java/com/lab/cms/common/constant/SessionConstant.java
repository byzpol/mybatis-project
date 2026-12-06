package com.lab.cms.common.constant;

/**
 * 本域常量：Session key、固定角色码、数据范围码、字段长度。
 *
 * <p>对应《企业开发规范清单》"禁止魔法值"一条。
 * 与团队主工程保持同一套常量口径（{@code LOGIN_USER / SESSION_TIMEOUT_SECONDS / ROLE_ADMIN}），
 * 便于后续合并零冲突。
 */
public final class SessionConstant {

    private SessionConstant() {
        throw new UnsupportedOperationException("常量类，禁止实例化");
    }

    // ==================== Session ====================

    /** Session 中登录用户的 key */
    public static final String LOGIN_USER = "LOGIN_USER";

    /** 登录超时（秒）：30 分钟 */
    public static final int SESSION_TIMEOUT_SECONDS = 30 * 60;

    // ==================== 固定角色码（与 sql/init.sql 严格一致）====================

    /** 超级管理员 */
    public static final String ROLE_ADMIN = "ROLE_ADMIN";
    /** 主编 */
    public static final String ROLE_CHIEF = "ROLE_CHIEF";
    /** 编辑 */
    public static final String ROLE_EDITOR = "ROLE_EDITOR";
    /** 审核员 */
    public static final String ROLE_AUDITOR = "ROLE_AUDITOR";
    /** 投稿人 */
    public static final String ROLE_AUTHOR = "ROLE_AUTHOR";
    /** 只读访客 */
    public static final String ROLE_VIEWER = "ROLE_VIEWER";

    /** 注册后默认分配的角色编码 */
    public static final String DEFAULT_ROLE_CODE = ROLE_AUTHOR;

    // ==================== 数据范围（与 sys_role.data_scope 一致）====================

    /** 全部数据 */
    public static final int DATA_SCOPE_ALL = 1;
    /** 自定义数据 */
    public static final int DATA_SCOPE_CUSTOM = 2;
    /** 本部门数据 */
    public static final int DATA_SCOPE_DEPT = 3;
    /** 本部门及以下数据 */
    public static final int DATA_SCOPE_DEPT_AND_CHILD = 4;
    /** 仅本人数据 */
    public static final int DATA_SCOPE_SELF = 5;

    // ==================== 字段长度（与 DDL 同一真相来源）====================

    /** 审批意见最大长度 */
    public static final int AUDIT_OPINION_MAX_LENGTH = 500;
    /** 申请理由最大长度 */
    public static final int APPLY_REASON_MAX_LENGTH = 500;
    /** 权限编码最大长度 */
    public static final int PERMISSION_CODE_MAX_LENGTH = 100;

    // ==================== 审计 ====================

    /** 系统操作人 ID（无登录态时审计字段填 0，与团队工程一致） */
    public static final Long SYSTEM_USER_ID = 0L;

    // ==================== 安全策略（登录锁定 / 口令强度 / 导出上限）====================

    /** 登录失败多少次后锁定账号 */
    public static final int LOGIN_MAX_FAIL = 5;
    /** 锁定时长（分钟） */
    public static final int LOGIN_LOCK_MINUTES = 15;
    /** 口令最小长度 */
    public static final int PASSWORD_MIN_LENGTH = 8;
    /** 口令最大长度 */
    public static final int PASSWORD_MAX_LENGTH = 32;
    /** 用户导出单次最大行数（防止一次导出把内存与响应打爆） */
    public static final int USER_EXPORT_MAX_ROWS = 5000;
    /** 在线用户列表最大条数（防止极端情况下列表过大） */
    public static final int ONLINE_USER_MAX = 1000;
}
