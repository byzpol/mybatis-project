package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 批量排序项（id + 新排序号）。
 *
 * <p>前端拖拽完成后一次性提交整组排序项，后端在一个事务内批量更新，
 * 避免逐条拖拽产生大量 SQL。</p>
 */
@Data
public class CategorySortItem implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类ID */
    @NotNull(message = "分类ID不能为空")
    private Long id;

    /** 新排序号 */
    @NotNull(message = "排序号不能为空")
    private Integer sortNo;
}
