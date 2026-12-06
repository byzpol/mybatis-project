package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 修改角色数据范围入参。
 */
@Data
public class DataScopeDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 1=全部 2=自定义 3=本部门 4=本部门及以下 5=仅本人 */
    @NotNull(message = "数据范围不能为空")
    @Min(value = 1, message = "数据范围取值为 1~5")
    private Integer dataScope;
}
