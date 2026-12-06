package com.lab.cms.dto;

import com.lab.cms.common.result.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 角色列表查询入参。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RoleQueryDTO extends PageQuery {

    private static final long serialVersionUID = 1L;

    /** 角色名（模糊） */
    private String roleName;

    /** 角色编码（模糊） */
    private String roleCode;

    /** 状态：0=停用 1=启用 */
    private Integer status;
}
