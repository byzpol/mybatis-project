package com.lab.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 批量排序项（分类 ID + 新排序号）。
 *
 * <p>来源：B 的 {@code com.cms.dto.CategorySortItem}，迁包而来。
 *
 * <h3>为什么是"批量"而不是"逐条拖拽就发一条"</h3>
 * <p>前端拖一次可能改变<b>整组</b>的顺序（比如把最后一个拖到最前，
 * 中间所有项的位置都要顺移）。逐条发请求有两个问题：
 * <ol>
 *   <li>N 条 SQL、N 个事务，中途失败就出现"一半新一半旧"的半排序状态；</li>
 *   <li>用户拖完看到的顺序和库里最终顺序对不上，刷新才发现乱了。</li>
 * </ol>
 * <p>一次提交整组 + 单事务，要么全生效要么全不生效。
 *
 * <p>⚠️ 本 DTO 没有 {@code categoryId} 字段，ID 就叫 {@code id} ——
 * 与 {@code cms_category.id} 对应，列表接口返回的也是 {@code id}，
 * 前端直接把节点对象里的 {@code id} 掏出来回传即可，不用改名。
 */
@Data
public class CategorySortItem implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 分类 ID */
    @NotNull(message = "分类ID不能为空")
    private Long id;

    /** 新排序号 */
    @NotNull(message = "排序号不能为空")
    private Integer sortNo;
}
