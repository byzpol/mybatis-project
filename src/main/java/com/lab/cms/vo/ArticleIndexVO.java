package com.lab.cms.vo;

import java.time.LocalDateTime;

/**
 * 检索结果展示对象。
 *
 * <p>字段与 D 原型一致（10 个），其中 {@code categoryName} 与 {@code authorName}
 * 来自 SQL 的 JOIN，不落库。
 *
 * <h3>为什么标题与摘要里会出现 {@code <em>} 标签</h3>
 * <p>关键字高亮由 {@code ArticleSearchService#highlight} 在<b>当前页的 10~20 条</b>
 * 上做字符串替换，不做全量处理。前端用 {@code v-html}（或等价手段）渲染即可。
 * <p>⚠️ 这意味着本 VO 的两个字段<b>不是纯文本</b>。如果调用方需要原文
 * （例如导出、二次编辑），必须自行去掉 {@code <em>} —— 或者在检索时不传 keyword。
 * 之所以不在 VO 里再给一份"无高亮原文"：那会让每行响应体积翻倍，
 * 而"要高亮就不要原文、要原文就不要高亮"是可以由调用方决定的。
 */
public class ArticleIndexVO {

    /** 索引表主键（不是文章 ID）。 */
    private Long id;

    /** 文章 ID，前端点进详情时用这个。 */
    private Long articleId;

    /** 标题（可能含 {@code <em>} 高亮标记）。 */
    private String title;

    /** 摘要（可能含 {@code <em>} 高亮标记）。 */
    private String summary;

    /** 分类 ID。 */
    private Long categoryId;

    /** 分类名（JOIN {@code cms_category}）。 */
    private String categoryName;

    /** 标签名逗号串（如 {@code Spring,MyBatis}）。 */
    private String tagNames;

    /** 发布时间。 */
    private LocalDateTime publishTime;

    /** 热度。 */
    private Integer heat;

    /** 作者名（JOIN {@code cms_article} → {@code sys_user.nickname}）。 */
    private String authorName;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getArticleId() {
        return articleId;
    }

    public void setArticleId(Long articleId) {
        this.articleId = articleId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public void setCategoryName(String categoryName) {
        this.categoryName = categoryName;
    }

    public String getTagNames() {
        return tagNames;
    }

    public void setTagNames(String tagNames) {
        this.tagNames = tagNames;
    }

    public LocalDateTime getPublishTime() {
        return publishTime;
    }

    public void setPublishTime(LocalDateTime publishTime) {
        this.publishTime = publishTime;
    }

    public Integer getHeat() {
        return heat;
    }

    public void setHeat(Integer heat) {
        this.heat = heat;
    }

    public String getAuthorName() {
        return authorName;
    }

    public void setAuthorName(String authorName) {
        this.authorName = authorName;
    }
}
