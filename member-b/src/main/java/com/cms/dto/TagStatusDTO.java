package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 标签启用/停用请求 DTO。
 *
 * <p>status：0 停用 1 启用。停用后不可被新文章打标，已绑定关系保留。</p>
 */
@Data
public class TagStatusDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 标签ID */
    @NotNull(message = "标签ID不能为空")
    private Long id;

    /** 目标状态：0 停用 1 启用 */
    @NotNull(message = "状态不能为空")
    private Integer status;
}
