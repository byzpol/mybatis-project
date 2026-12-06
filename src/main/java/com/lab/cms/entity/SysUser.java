package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 用户实体，对应表 {@code sys_user}（六张核心表之一）。
 *
 * <h3>字段口径（与团队主工程 cms-mis 保持一致，逐字段核对过）</h3>
 * <p>显示名是 {@code nickname}（不是 real_name）；{@code status} 默认 1（正常），
 * 与内容域 {@code cms_article.status} 默认 0（草稿）方向相反 —— 不要复用同一套默认值直觉。
 *
 * <h3>业务域三的两处扩展</h3>
 * <ul>
 *   <li>{@code dept_id}：数据权限「本部门 / 本部门及以下」的判定依据。</li>
 *   <li>{@code deptName / roleNames}：{@code @TableField(exist = false)} 的展示字段，
 *       由联表查询或组装填充，不参与 INSERT/UPDATE。</li>
 * </ul>
 *
 * <h3>密码字段</h3>
 * <p>库里只有 BCrypt 密文；实体上再加 {@code @JsonIgnore} 做纵深防御 ——
 * 万一某处直接返回了 Entity，响应里也不会出现密码哈希。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_user")
public class SysUser extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 登录用户名，唯一索引 uk_username */
    @TableField("username")
    private String username;

    /** 密码（BCrypt 密文）。永不存明文、永不返回前端。 */
    @TableField("password")
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String password;

    /** 显示昵称 */
    @TableField("nickname")
    private String nickname;

    /** 手机号 */
    @TableField("phone")
    private String phone;

    /** 邮箱 */
    @TableField("email")
    private String email;

    /** 头像 URL */
    @TableField("avatar")
    private String avatar;

    /** 所属部门ID（逻辑外键 sys_dept.id） */
    @TableField("dept_id")
    private Long deptId;

    /** 账号状态：0=禁用 1=正常 */
    @TableField("status")
    private Integer status;

    /** 最近登录时间 */
    @TableField("last_login_time")
    private LocalDateTime lastLoginTime;

    // ==================== 非表字段（列表页展示用）====================

    /** 部门名称（联表带出） */
    @TableField(exist = false)
    private String deptName;

    /** 角色名，逗号分隔（联表带出） */
    @TableField(exist = false)
    private String roleNames;
}
