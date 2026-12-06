package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 启停入参（用户/角色共用）。
 */
@Data
public class StatusDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 0=禁用/停用，1=正常/启用 */
    @NotNull(message = "状态不能为空")
    @Min(value = 0, message = "状态只能是 0 或 1")
    @Max(value = 1, message = "状态只能是 0 或 1")
    private Integer status;
}
