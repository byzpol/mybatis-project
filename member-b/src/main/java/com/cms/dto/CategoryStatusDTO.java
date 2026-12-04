package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 分类启用/停用提交请求 DTO。
 *
 * <p>启停不直接改状态，而是提交审批：changeType 取
 * {@link com.cms.enums.ChangeTypeEnum} 的 3启用 / 4停用。</p>
 */
@Data
public class CategoryStatusDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类ID */
    @NotNull(message = "分类ID不能为空")
    private Long id;

    /** 变更类型：3启用 4停用（见 ChangeTypeEnum） */
    @NotNull(message = "变更类型不能为空")
    private Integer changeType;
}
