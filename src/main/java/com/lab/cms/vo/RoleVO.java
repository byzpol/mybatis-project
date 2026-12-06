package com.lab.cms.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 角色视图对象。
 *
 * <p>比实体多三个展示字段：{@code dataScopeDesc}（档位文案）、
 * {@code userCount}（该角色下人数）、{@code permissionCount}（已授权限数）。
 * 后两个用一条子查询带出，避免列表页 N+1 查询。
 */
@Data
public class RoleVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String roleCode;
    private String roleName;
    private String description;
    /** 数据范围：1=全部 2=自定义 3=本部门 4=本部门及以下 5=仅本人 */
    private Integer dataScope;
    /** 数据范围文案 */
    private String dataScopeDesc;
    private Integer sort;
    /** 状态：0=停用 1=启用 */
    private Integer status;
    /** 该角色下用户数 */
    private Long userCount;
    /** 该角色已授权限数 */
    private Long permissionCount;
    private LocalDateTime createTime;
}
