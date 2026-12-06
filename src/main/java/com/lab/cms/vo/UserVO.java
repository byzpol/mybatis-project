package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 用户列表/详情视图对象。
 *
 * <h3>为什么不用实体直接出参</h3>
 * <p>实体里有 {@code password}、{@code deleted}、审计字段；列表还需要
 * {@code deptName}、{@code roleNames} 这类联表信息。用 VO 出参可以把
 * "对外契约"和"表结构"解耦 —— 表加字段不会意外泄漏到接口上。
 */
@Data
public class UserVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String username;
    private String nickname;
    private String phone;
    private String email;
    private String avatar;
    private Long deptId;
    private String deptName;
    /** 账号状态：0=禁用 1=正常 */
    private Integer status;
    /** 角色名，逗号分隔，如 "编辑,投稿人" */
    private String roleNames;
    /** 角色ID列表（详情/分配角色弹窗回填用） */
    private java.util.List<Long> roleIds;
    private LocalDateTime lastLoginTime;
    private LocalDateTime createTime;
}
