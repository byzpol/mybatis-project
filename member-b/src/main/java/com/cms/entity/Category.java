package com.cms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cms.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 内容分类实体（对应表 cms_category，自关联无限级树）。
 *
 * <p>树形结构三件套 {@code parentId + level + sortNo} 在建表与新增时确定；
 * 状态字段 {@code status} 取值见 {@link com.cms.enums.CategoryStatusEnum}。
 * 文章原则上挂载在末级分类（{@code isLeaf = 1}）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cms_category")
public class Category extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 分类ID，主键，自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 分类编码，业务唯一，便于跨系统对接 */
    private String categoryCode;

    /** 分类名称 */
    private String categoryName;

    /** 父级ID，根节点为 0 */
    private Long parentId;

    /** 层级，从 1 开始 */
    private Integer level;

    /** 同级排序号，数字越小越靠前 */
    private Integer sortNo;

    /** 状态：0草稿 1待审批 2已启用 3已驳回 4已停用（见 CategoryStatusEnum） */
    private Integer status;

    /** 是否末级：0 否 1 是 */
    private Integer isLeaf;

    /** 分类描述 */
    private String description;
}
