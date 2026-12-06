package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.io.Serializable;

/**
 * 新增/修改部门入参。
 */
@Data
public class DeptSaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 父部门ID，0=顶级 */
    private Long parentId;

    @NotBlank(message = "部门名称不能为空")
    @Size(max = 50, message = "部门名称长度不能超过 50")
    private String deptName;

    private Integer orderNum;

    @Size(max = 50, message = "负责人长度不能超过 50")
    private String leader;

    @Size(max = 20, message = "电话长度不能超过 20")
    private String phone;

    @Size(max = 100, message = "邮箱长度不能超过 100")
    private String email;

    /** 状态：0=停用 1=启用 */
    private Integer status;
}
