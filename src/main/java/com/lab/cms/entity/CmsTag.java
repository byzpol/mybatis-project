package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 标签实体，对应表 {@code cms_tag}。
 *
 * <h3>⚠️ 库表列名是 {@code tag_name} 不是 {@code name}</h3>
 * <p>这是本项目登记过的"想当然"陷阱：{@code cms_category} 用 {@code category_name}、
 * {@code sys_user} 用 {@code nickname}，顺手把标签写成 {@code name} 不会报编译错，
 * 只会在运行时报 {@code Unknown column 'name'}。
 *
 * <h3>⚠️⚠️ 合并后关键事实变了：<b>本表没有唯一键</b></h3>
 * <p>A 原来的 {@code init.sql} 里有 {@code uk_tag_name(tag_name, deleted)}，
 * 本类原先的注释整段在讲"这个唯一键让同名标签只能被逻辑删除一次"。
 * <b>合并后的 DDL 没有这个唯一键</b>，原因是它与
 * {@link CmsArticleTag} 同一处的取舍（见那边的类注释）：
 * 唯一键带 {@code deleted} 会挡住"解绑再绑"的循环，最终选择不加。
 *
 * <p>因此：
 * <ul>
 *   <li><b>"同名标签只能删一次"的问题不存在了</b> —— 那条历史约束随唯一键一起消失。</li>
 *   <li><b>同名标签的重复要靠应用层拦</b>。库表只有 {@code idx_tag_name} 普通索引，
 *       {@code TagServiceImpl#createTag} 的"先查后插"是唯一防线，
 *       并发下有产生同名标签的窗口 —— 与分类域 {@code requireNameUnique} 同一类取舍。</li>
 * </ul>
 *
 * <h3>{@code description} 是合并时新增的列</h3>
 * <p>B 的标签管理需要"标签说明"（如「Spring」这个标签到底指框架还是季节），
 * A 原来没有这一列。列可空，A 侧不填也不影响；标签管理页由 B 补充后使用。
 *
 * <h3>{@code use_count} 是冗余列，不是真相</h3>
 * <p>它是 {@code cms_article_tag} 里该标签出现次数的<b>缓存</b>，用途是热度排序。
 * 真相在关联表的 {@code COUNT(*)}。两者可能不一致（种子数据就不一定对得上），
 * 因此本项目口径是：
 * <ul>
 *   <li><b>展示热度</b>用 {@code use_count}（一次查询拿到，不用 JOIN）；</li>
 *   <li><b>删除保护</b>用关联表的实时 {@code COUNT(*)} —— 保护必须是硬的，
 *       不能依赖一个可能漂移的冗余列。</li>
 * </ul>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cms_tag")
public class CmsTag extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 标签名称（库表列名 {@code tag_name}）。 */
    @TableField("tag_name")
    private String tagName;

    /** 被引用次数（冗余缓存列，真相在 {@code cms_article_tag}）。 */
    @TableField("use_count")
    private Integer useCount;

    /** 状态：0 停用 / 1 启用。停用的标签不可再打到文章上。 */
    @TableField("status")
    private Integer status;

    /**
     * 标签说明（B 的业务字段，可空）。
     * <p>用途是消歧：同一个词在不同语境下含义不同（如「Spring」可以是框架也可以是季节），
     * 标签管理页需要一个地方写清楚。
     */
    @TableField("description")
    private String description;
}
