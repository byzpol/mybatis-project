package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 文章检索索引实体，对应表 {@code cms_article_index}。
 *
 * <h3>为什么要有这张表</h3>
 * <p>{@code cms_article} 有 {@code content MEDIUMTEXT}，直接在上面做
 * {@code LIKE '%关键字%'} 是全表扫描 + 读满页，几十篇文章就能把查询拖到百毫秒级。
 * 索引表只留"检索要用到的窄列"，行宽小、页内条数多，同样的 LIKE 快一个量级。
 * <p>这不是"缓存"，是<b>派生数据</b>：真相永远是 {@code cms_article}，
 * 本表可以为空、可以重建、允许短暂不一致（由 {@link com.lab.cms.service.ArticleIndexSyncService} 追平）。
 *
 * <h3>⚠️ 本表有唯一键 {@code uk_ai_article(article_id)}</h3>
 * <p>所以同步只能 {@code upsert}，不能"先删后插"——后者在并发下会撞唯一键。
 * 见 {@code ArticleIndexSyncService#syncIndex}。
 *
 * <h3>与 D 原型的三处差异（合并时修正，都是必要的）</h3>
 * <ol>
 *   <li><b>补 {@code index_status}</b>：D 的实体只有 9 个字段，漏了这列。
 *       没有它就无法"下架文章后让索引失效"，只能物理删行 —— 而删行会让
 *       "重新上架"时丢失历史热度。</li>
 *   <li><b>{@code publish_time} 用 {@link LocalDateTime} 不用 {@link java.util.Date}</b>：
 *       全项目统一 {@code java.time}，{@code Date} 混进来会让
 *       {@code JsonUtils} 与 Jackson 的序列化出现两套格式。</li>
 *   <li><b>删掉 D 的 {@code update_at} 列</b>：它与基类的 {@code update_time}
 *       语义完全重复（两列都是 {@code ON UPDATE CURRENT_TIMESTAMP}），
 *       保留两列会让"哪列才是真的更新时间"变成一个问题。
 *       合并后的 DDL 已删该列（原表 0 行，改动零风险）。</li>
 * </ol>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cms_article_index")
public class ArticleIndex extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 索引状态：0 = 已失效（文章下架/删除），1 = 有效。 */
    public static final int STATUS_INVALID = 0;
    /** 索引状态：1 = 有效（可被检索到）。 */
    public static final int STATUS_VALID = 1;

    /** 文章 ID（逻辑外键 {@code cms_article.id}，唯一）。 */
    @TableField("article_id")
    private Long articleId;

    /** 标题（冗余，检索与展示都不回主表）。 */
    @TableField("title")
    private String title;

    /** 摘要（可空）。 */
    @TableField("summary")
    private String summary;

    /**
     * 关键词（空格分隔，用于 LIKE 检索）。
     * <p>{@code cms_article} 没有这一列，由同步任务从标题与摘要中提取，
     * 也可由作者在编辑页手工填写。为空不影响检索（另行匹配 title/summary）。
     */
    @TableField("keywords")
    private String keywords;

    /** 分类 ID（冗余，避免检索时 JOIN 分类表拿 id）。 */
    @TableField("category_id")
    private Long categoryId;

    /** 标签名逗号串（冗余；精确按 tagId 过滤见 {@code ArticleSearchDTO.tagIds} 的 FIND_IN_SET 写法）。 */
    @TableField("tag_names")
    private String tagNames;

    /** 发布时间（检索排序与时间区间过滤的主列）。 */
    @TableField("publish_time")
    private LocalDateTime publishTime;

    /** 热度（浏览 + 点赞加权，排序用）。 */
    @TableField("heat")
    private Integer heat;

    /** 索引状态：0 已失效 / 1 有效。详见 {@link #STATUS_VALID}。 */
    @TableField("index_status")
    private Integer indexStatus;
}
