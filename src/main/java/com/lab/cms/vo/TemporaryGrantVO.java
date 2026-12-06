package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 临时授权视图对象（"这条权限什么时候到期"）。
 *
 * <p>与 {@code RoleVO} 的区别：这是"用户 × 角色 × 有效期"的视角，
 * 回答的是"张三现在有哪些限时权限、什么时候会自动消失"。
 */
@Data
public class TemporaryGrantVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** sys_user_role 主键（撤销时用它，不用 userId+roleId 组合） */
    private Long id;

    private Long userId;
    private String username;
    private String nickname;

    private Long roleId;
    private String roleName;
    private String roleCode;

    private LocalDateTime startTime;
    private LocalDateTime endTime;

    /** 剩余有效时长（小时；已到期为 0） */
    private Long remainHours;

    /** 是否已到期（到期由定时任务回收，这里给前端一个即时判断） */
    private Boolean expired;

    /** 是否已生效（startTime 在未来时为 false） */
    private Boolean effective;

    /** 来源工单ID（可空：管理员直通车授权的没有工单） */
    private Long applyId;
}
