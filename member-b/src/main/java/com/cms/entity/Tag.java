package com.cms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.cms.common.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 标签实体（对应表 cms_tag）。
 *
 * <p>{@code useCount} 在文章打标/解绑时维护，用于标签库的使用次数统计；
 * {@code status}：0 停用 1 启用。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cms_tag")
public class Tag extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 标签ID，主键，自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 标签名称，唯一 */
    private String tagName;

    /** 被文章引用次数，打标/解绑时维护 */
    private Integer useCount;

    /** 状态：0停用 1启用 */
    private Integer status;

    /** 标签描述 */
    private String description;
}
