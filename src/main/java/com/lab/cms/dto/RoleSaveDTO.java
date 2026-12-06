package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 新增/修改角色入参。
 */
@Data
public class RoleSaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "角色编码不能为空")
    @Pattern(regexp = "^ROLE_[A-Z_]{2,30}$", message = "角色编码格式应为 ROLE_XXX（大写字母与下划线）")
    private String roleCode;

    @NotBlank(message = "角色名称不能为空")
    @Size(max = 50, message = "角色名称长度不能超过 50")
    private String roleName;

    @Size(max = 255, message = "角色描述长度不能超过 255")
    private String description;

    /** 数据范围：1~5，缺省 5（仅本人，最严格） */
    @Min(value = 1, message = "数据范围取值为 1~5")
    @Max(value = 5, message = "数据范围取值为 1~5")
    private Integer dataScope;

    private Integer sort;

    /** 状态：0=停用 1=启用 */
    private Integer status;
}
