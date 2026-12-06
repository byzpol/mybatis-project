package com.lab.cms.dto;

import com.lab.cms.common.result.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用户列表查询入参。
 *
 * <p>继承 {@link PageQuery} 获得 {@code page/size/sortField/sortOrder} 与安全排序校验。
 * ⚠️ 这里<b>不接受</b>前端传"数据权限参数"：数据范围只能由后端依据角色推导，
 * 允许前端传等于把越权钥匙交出去。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class UserQueryDTO extends PageQuery {

    private static final long serialVersionUID = 1L;

    /** 用户名（模糊） */
    private String username;

    /** 昵称（模糊） */
    private String nickname;

    /** 手机号（模糊） */
    private String phone;

    /** 状态：0=禁用 1=正常 */
    private Integer status;

    /** 部门ID（含子孙部门） */
    private Long deptId;

    /** 角色ID */
    private Long roleId;
}
