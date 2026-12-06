package com.lab.cms.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lab.cms.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 文章-标签关联实体，对应表 {@code cms_article_tag}。
 *
 * <h3>⚠️ 这是一张"关联表"，但仍然给它逻辑删除</h3>
 * <p>纯关联表在教科书里通常直接物理删除（插一行、删一行，没有历史价值）。
 * 本项目不这样做，原因有二：
 * <ol>
 *   <li>21 张表统一带 {@code deleted} + 审计四字段是硬约束，
 *       开一个例外会让"全表口径一致"这句话立不住；</li>
 *   <li>审计四字段在这里<b>是有用的</b>：{@code create_by} 是"谁给它打的标"、
 *       {@code update_by} 是"谁取消的" —— 物理删除会把这些一起抹掉。</li>
 * </ol>
 *
 * <h3>⚠️⚠️ 合并后有一处关键事实变了：<b>本表没有唯一键</b></h3>
 * <p>A 原来的 {@code init.sql} 里有
 * {@code uk_article_tag(article_id, tag_id, deleted)}，
 * 本类原先的注释也整段建立在"有唯一键、所以要复活"的推理上。
 *
 * <p><b>合并后的 DDL 没有这个唯一键</b>，理由：
 * B 的分类标签域里存在"解绑 → 再绑 → 再解绑"的序列，若唯一键是
 * {@code (article_id, tag_id, deleted)}，第二次解绑就会撞 1062
 * （库中已有 {@code (A,T,1)}，又要写入一条 {@code (A,T,1)}）。
 * 两边都要能用，只能取其一，最终选择<b>不加唯一键、由应用层保证单行</b>。
 *
 * <h3>那么"单行"怎么保证</h3>
 * <p>靠 {@link com.lab.cms.mapper.CmsArticleTagMapper} 的"先查后插 + 复活"三步：
 * <pre>
 *   ① selectAnyRowId(articleId, tagId)   ← 含已删除行，不经过逻辑删除改写
 *   ② 查到 → reviveRow(id)               （deleted: 1 → 0）
 *      查不到 → INSERT 一行新的
 *   ③ 取消 → softDeleteRow(id)           （deleted: 0 → 1）
 * </pre>
 * <p>只要所有写入口都走这三步，库里对任意 {@code (article_id, tag_id)}
 * <b>永远只有一行</b>，序列可以无限循环。
 *
 * <p>⚠️ <b>代价必须如实登记</b>：没有唯一键就没有数据库兜底。
 * 两个请求并发执行"① 查不到 → ① 查不到 → 都 INSERT"时，
 * 会产生<b>两行 {@code (A,T,0)}</b>，表现为前端标签重复显示。
 * 概率低（同一用户对同一文章同一标签的并发操作），但确实存在。
 * 缓解办法是在标签聚合查询里加 {@code DISTINCT}；
 * 彻底解决要加唯一键，但那会挡住 B 的二次解绑 —— 取舍已定，不再回改。
 *
 * <h3>{@code bind_by} / {@code bind_time} 与审计四字段的关系</h3>
 * <p>这两个是 B 的业务字段（"谁在什么时候把这个标签绑上去的"），
 * 语义与 {@code create_by} / {@code create_time} 重叠，但<b>生命周期不同</b>：
 * 复活一行时 {@code create_*} 保持不变（首次绑定的痕迹），
 * {@code bind_*} 应当刷新成本次绑定的时间与人。
 * A 侧目前的复活逻辑只更新 {@code update_*}，不写 {@code bind_*}
 * —— 这两列暂时为 null，等 B 并入时由 B 的绑定逻辑写入。
 * 两列均可空，不影响现有功能。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cms_article_tag")
public class CmsArticleTag extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 文章 ID（逻辑外键 {@code cms_article.id}）。 */
    @TableField("article_id")
    private Long articleId;

    /** 标签 ID（逻辑外键 {@code cms_tag.id}）。 */
    @TableField("tag_id")
    private Long tagId;

    /**
     * 绑定人 ID（B 的业务字段，可空）。
     * <p>与 {@code create_by} 的区别见类注释末节：复活时应刷新，首次绑定时二者相同。
     */
    @TableField("bind_by")
    private Long bindBy;

    /**
     * 绑定时间（B 的业务字段，可空）。
     * <p>⚠️ 与 {@code create_time} 不同：复活一行时 {@code create_time} 不变，
     * 本字段应刷新为本次绑定时间。
     */
    @TableField("bind_time")
    private LocalDateTime bindTime;
}
