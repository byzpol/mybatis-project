package com.cms.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 文章-标签关联实体（对应表 cms_article_tag）。
 *
 * <p>数据库层有 (article_id, tag_id) 联合唯一索引防止重复打标；
 * 解绑采用物理删除，因此不继承 {@link BaseEntity}，不含逻辑删除字段。</p>
 */
@Data
@TableName("cms_article_tag")
public class ArticleTag implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关联ID，主键，自增 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 文章ID */
    private Long articleId;

    /** 标签ID */
    private Long tagId;

    /** 绑定操作人ID */
    private Long bindBy;

    /** 绑定时间 */
    private Date bindTime;
}
