package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 登录日志实体，对应表 {@code sys_login_log}。
 *
 * <p>登录成功与失败都记录（失败时 {@code loginStatus = 2}）。
 *
 * <h3>为什么失败也要记</h3>
 * <p>"连续登录失败"是账号被盗的第一信号。若只记成功，
 * 攻击者爆破密码的过程在日志里完全看不到 —— 这正是安全审计最需要的数据。
 * {@code idx_status_time} 索引就是为"查某时间段内的连续失败"设计的。
 *
 * <h3>⚠️ 绝不记录密码</h3>
 * <p>本类**没有** password 字段。登录失败时记录的是
 * {@code message = "用户名或密码错误"}，而不是用户输入的内容。
 * 这是《企业开发规范清单》3-8 条的要求。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_login_log")
public class SysLoginLog extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 登录时输入的用户名（失败时也记，便于排查"谁在爆破"） */
    @TableField("username")
    private String username;

    /** 用户 ID。登录失败或用户名不存在时为 null */
    @TableField("user_id")
    private Long userId;

    /** 客户端 IP */
    @TableField("ip")
    private String ip;

    /**
     * 登录地点（合并时新增的可空列，A 侧不填）。
     * <p>D 的安全审计需要按地区聚合"异地登录"，例如
     * 「同一个账号一小时内在两个城市登录」是盗号的高置信信号。
     * <p>⚠️ 本列<b>不由后端解析 IP 得出</b>：把 IP 段映射到城市需要维护离线库
     * 或调第三方接口，两者都不适合放进课程项目的请求链路（一次登录多一次外部依赖）。
     * 目前的口径是：前端/网关若已解析则透传，没有就留 null，
     * <b>不用"内网/未知"之类的假值填充</b> —— null 是"不知道"，假值是"编的"。
     */
    @TableField("login_location")
    private String loginLocation;

    /** User-Agent（截断到 500 字符）。用于识别异常客户端 */
    @TableField("user_agent")
    private String userAgent;

    /**
     * 登录状态：{@code 1 成功 / 2 失败}。
     * <p>⚠️ 取值以**库表**为准（{@code sys_login_log.login_status} 的列注释与种子数据
     * 都是 {@code 1}/{@code 2}）。历史代码传的是 {@code 0}，与本注释此前的
     * {@code "1 成功 / 0 失败"} 一样属于口径不一致，S20 已统一到 {@code 1/2}。
     * <p>注意它**不**与 {@code sys_oper_log.status} 同口径：后者的 1/0 表示成功/失败，
     * 两者语义相近但取值不同，不要互相套用。
     */
    @TableField("login_status")
    private Integer loginStatus;

    /** 结果说明，如 "登录成功" / "用户名或密码错误" / "账号已被禁用" */
    @TableField("message")
    private String message;

    /** 登录时间 */
    @TableField("login_time")
    private LocalDateTime loginTime;
}
