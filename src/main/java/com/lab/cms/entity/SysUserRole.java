package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 用户-角色关联实体，对应表 {@code sys_user_role}。
 *
 * <h3>为什么关联表也继承 BaseEntity</h3>
 * <p>"谁在什么时候给谁授了角色"本身就是审计信息。联合唯一索引
 * {@code uk_user_role(user_id, role_id, deleted)} 保证同一对关系不被重复插入。
 *
 * <h3>临时授权的三个字段（有效期）</h3>
 * <ul>
 *   <li>{@code startTime}：生效时间，为空表示立即生效；</li>
 *   <li>{@code endTime}：到期时间，<b>为空表示永久</b>；</li>
 *   <li>{@code applyId}：来源工单，到期回收时凭它把"回收"写回原工单的时间线。</li>
 * </ul>
 * <p>到期回收由 {@code GrantExpireService} 定时扫描 {@code end_time < now()} 完成，
 * 回收后物理删除本行并写审批流水 —— 关联表用物理删除的原因见 {@code SysUserRoleMapper}。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_user_role")
public class SysUserRole extends com.lab.cms.base.BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableField("user_id")
    private Long userId;

    @TableField("role_id")
    private Long roleId;

    /** 授权生效时间（NULL=立即生效） */
    @TableField("start_time")
    private LocalDateTime startTime;

    /** 授权到期时间（NULL=永久） */
    @TableField("end_time")
    private LocalDateTime endTime;

    /** 来源工单ID（临时授权审批通过后写入） */
    @TableField("apply_id")
    private Long applyId;
}
