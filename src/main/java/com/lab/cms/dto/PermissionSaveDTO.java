package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 新增/修改权限点入参。
 */
@Data
public class PermissionSaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "权限编码不能为空")
    @Pattern(regexp = "^[a-z][a-z0-9]*(:[a-z][a-zA-Z0-9]*){1,3}$",
            message = "权限编码格式应为 资源:动作，如 system:user:add")
    @Size(max = 100, message = "权限编码长度不能超过 100")
    private String permissionCode;

    @NotBlank(message = "权限名称不能为空")
    @Size(max = 50, message = "权限名称长度不能超过 50")
    private String permissionName;

    /** 类型：1=菜单 2=按钮 3=接口 */
    @Min(value = 1, message = "类型取值为 1~3")
    @Max(value = 3, message = "类型取值为 1~3")
    private Integer permType;

    /** 父级ID，0=顶级 */
    private Long parentId;

    @Size(max = 200, message = "路径长度不能超过 200")
    private String path;

    @Size(max = 10, message = "HTTP 方法长度不能超过 10")
    private String httpMethod;

    @Size(max = 50, message = "图标长度不能超过 50")
    private String icon;

    private Integer sort;

    /** 状态：0=停用 1=启用 */
    private Integer status;
}
