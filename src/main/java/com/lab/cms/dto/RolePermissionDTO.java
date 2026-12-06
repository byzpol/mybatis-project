package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;
import java.util.List;

/**
 * 角色授权入参（全量覆盖）。
 *
 * <p>授权是本域最敏感的动作，因此做了三道保护（见 {@code RoleServiceImpl#grantPermissions}）：
 * ① 不能改超级管理员角色的权限；② 只允许授权已启用的权限点；
 * ③ 授权后立即失效该角色下所有用户的鉴权缓存。
 */
@Data
public class RolePermissionDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "权限列表不能为 null（清空请传空数组）")
    private List<Long> permissionIds;
}
