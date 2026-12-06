package com.lab.cms.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文章检索入参。
 *
 * <p>五个过滤条件都可为空，为空则不参与过滤。
 *
 * <h3>⚠️ 与 D 原型的一处关键差异：<b>没有"默认近 30 天"</b></h3>
 * <p>D 的原实现在 {@code ArticleSearchService#search} 里做了这件事：
 * <pre>
 * if (dto.getBeginTime() == null &amp;&amp; dto.getEndTime() == null) {
 *     dto.setBeginTime(LocalDateTime.now().minusDays(30));
 * }
 * </pre>
 * <p>动机是"防止前端漏传导致全表扫描"，这个动机本身是对的，
 * 但它带来一个<b>更严重的问题</b>：用户搜一个三个月前发布的文章标题，
 * 明明标题一模一样，却<b>搜不到，而且界面不会提示"我只搜了最近 30 天"</b>。
 * <p>这是"性能优化悄悄改变了功能语义"的典型 —— 用户会认为检索坏了。
 * <p>本项目的取舍：<b>默认不限制时间</b>，理由有三：
 * <ol>
 *   <li>索引表是窄表（无 {@code content}），{@code publish_time} 上有索引，
 *       不做时间过滤时的代价是"多扫几页"，而不是"扫 MEDIUMTEXT 全表"；</li>
 *   <li>检索是<b>用户主动表达意图</b>的操作，结果集应该忠实于他输入的条件；</li>
 *   <li>真要限制时间，前端有 {@code beginTime/endTime} 两个字段可传，
 *       而且界面上能看到自己填了什么。</li>
 * </ol>
 * <p>需要"热点/最新"这类限制时，用 {@link #sort}（{@code heat}）而不是偷偷砍时间范围。
 */
public class ArticleSearchDTO {

    /** 关键字：同时匹配 title 与 summary（子串，非分词）。 */
    private String keyword;

    /** 分类 ID（精确）。 */
    private Long categoryId;

    /** 标签 ID 列表（任一命中即可，{@code FIND_IN_SET} 匹配 {@code tag_names}）。 */
    private List<Long> tagIds;

    /** 发布时间下界（含）。 */
    private LocalDateTime beginTime;

    /** 发布时间上界（含）。 */
    private LocalDateTime endTime;

    /**
     * 文章状态（精确，回表 {@code cms_article.status} 过滤）。
     * <p>⚠️ 只有"已发布"（{@code status = 5}）的文章会进索引，
     * 所以本字段实际很少用；保留是为了将来"预览未发布稿"的检索场景。
     */
    private Integer status;

    /** 排序：{@code heat} = 按热度；其它任何值 = 按发布时间倒序。 */
    private String sort = "publish_time";

    /** 页码，从 1 开始。 */
    private Integer pageNum = 1;

    /** 每页条数，Service 侧会夹到 [1, 100]。 */
    private Integer pageSize = 10;

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public List<Long> getTagIds() {
        return tagIds;
    }

    public void setTagIds(List<Long> tagIds) {
        this.tagIds = tagIds;
    }

    public LocalDateTime getBeginTime() {
        return beginTime;
    }

    public void setBeginTime(LocalDateTime beginTime) {
        this.beginTime = beginTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    public void setEndTime(LocalDateTime endTime) {
        this.endTime = endTime;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getSort() {
        return sort;
    }

    public void setSort(String sort) {
        this.sort = sort;
    }

    public Integer getPageNum() {
        return pageNum;
    }

    public void setPageNum(Integer pageNum) {
        this.pageNum = pageNum;
    }

    public Integer getPageSize() {
        return pageSize;
    }

    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize;
    }
}
