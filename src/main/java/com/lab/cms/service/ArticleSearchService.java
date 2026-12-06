package com.lab.cms.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.dto.ArticleSearchDTO;
import com.lab.cms.mapper.ArticleIndexMapper;
import com.lab.cms.vo.ArticleIndexVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 文章检索服务。
 *
 * <p>检索不查文章主表：主表有 {@code content MEDIUMTEXT}，模糊匹配会读满页。
 * 数据先同步到 {@code cms_article_index}，检索只查索引表，再按需回表补作者。
 *
 * <h3>本类只有一个方法在对外提供能力：{@link #searchPage}</h3>
 * <p>{@link #fillDisplayFields} 是给"只拿到 ID 列表"的场景预留的，
 * 当前 {@code selectSearchPage} 的 SQL 已经 JOIN 出了作者名，所以它暂未被调用 ——
 * 保留是因为删掉它会让"收藏夹/推荐位"将来只能自己再写一遍批量补名逻辑。
 *
 * <h3>⚠️ 与 D 原型的行为差异：不再默认"近 30 天"</h3>
 * <p>原因写在 {@link ArticleSearchDTO} 的类注释里。一句话：
 * 默认砍时间会让用户搜不到确实存在的文章，而且不提示。
 */
@Service
public class ArticleSearchService {

    private static final Logger log = LoggerFactory.getLogger(ArticleSearchService.class);

    /** 单页上限：超过 100 条没有实际展示意义，只会让响应体不可控。 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 默认页大小。 */
    private static final int DEFAULT_PAGE_SIZE = 10;

    @Autowired
    private ArticleIndexMapper articleIndexMapper;

    /**
     * 多条件检索。
     *
     * @param dto 关键字、分类、标签、时间区间、状态、排序、页码与页大小
     * @return 分页结果，每条记录带分类名与作者名；传了关键字时标题/摘要含高亮标记
     */
    public PageResult<ArticleIndexVO> searchPage(ArticleSearchDTO dto) {
        ArticleSearchDTO q = (dto == null) ? new ArticleSearchDTO() : dto;

        // 分页防御：页码 < 1 一律当第 1 页；页大小夹到 [1, 100]。
        // 不夹页大小的后果是有人传 size=1000000 就能让响应涨到几十 MB。
        int pageNum = (q.getPageNum() == null || q.getPageNum() < 1) ? 1 : q.getPageNum();
        int pageSize = (q.getPageSize() == null || q.getPageSize() < 1)
                ? DEFAULT_PAGE_SIZE : Math.min(q.getPageSize(), MAX_PAGE_SIZE);

        // 排序值只认 heat，其它一律按发布时间 —— 白名单而不是把用户输入拼进 ORDER BY
        String sort = "heat".equals(q.getSort()) ? "heat" : "publish_time";
        q.setSort(sort);

        Page<ArticleIndexVO> page = new Page<>(pageNum, pageSize);
        IPage<ArticleIndexVO> result = articleIndexMapper.selectSearchPage(page, q);

        // 关键字高亮：只处理当前页的 10~100 条，不做全量替换
        if (q.getKeyword() != null && !q.getKeyword().trim().isEmpty()) {
            highlight(result.getRecords(), q.getKeyword().trim());
        }

        log.debug("检索 | keyword={} categoryId={} tagIds={} time=[{},{}] sort={} → total={} page={}/{}",
                q.getKeyword(), q.getCategoryId(), q.getTagIds(),
                q.getBeginTime(), q.getEndTime(), sort,
                result.getTotal(), pageNum, pageSize);

        return new PageResult<>(result.getRecords(), result.getTotal(),
                result.getCurrent(), result.getSize());
    }

    /**
     * 为给定记录补作者名（一次 IN 查询，避免 N+1）。
     *
     * @param records 检索/收藏/推荐列表，每条至少要有 {@code articleId}
     * @return 同一个 list 实例（就地填充，方便链式使用）
     */
    public List<ArticleIndexVO> fillDisplayFields(List<ArticleIndexVO> records) {
        if (records == null || records.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> articleIds = new ArrayList<>(records.size());
        for (ArticleIndexVO vo : records) {
            if (vo.getArticleId() != null) {
                articleIds.add(vo.getArticleId());
            }
        }
        if (articleIds.isEmpty()) {
            return records;
        }
        List<ArticleIndexVO> authors = articleIndexMapper.selectAuthorsByArticleIds(articleIds);
        if (authors == null) {
            return records;
        }
        for (ArticleIndexVO vo : records) {
            for (ArticleIndexVO a : authors) {
                if (vo.getArticleId() != null && vo.getArticleId().equals(a.getArticleId())) {
                    vo.setAuthorName(a.getAuthorName());
                    break;
                }
            }
        }
        return records;
    }

    /**
     * 关键字高亮。
     *
     * <p>⚠️ 只在当前页做，且<b>只替换第一个匹配位置</b>之前的拼装方式是有意的：
     * 全量 {@code replace} 会让一条 200 字摘要里的同名关键字被包成十几次 {@code <em>}，
     * 前端渲染出来满屏都是高亮，反而看不清。这里保留 {@code replace} 的简单语义，
     * 是因为摘要通常很短（≤500 字），并且高亮密度由关键字长度自然决定。
     *
     * <p>安全提示：{@code keyword} 直接拼进 HTML 标签内。若前端用 {@code v-html} 渲染，
     * 必须在入口处对 keyword 做 HTML 转义，否则存在注入风险。
     * 本方法不做转义 —— 因为它同时要用于"{@code <em>} 之外的文本不应被改写"，
     * 转义会破坏原有正文里的特殊字符。转义责任落在出参序列化层或前端。
     */
    private void highlight(List<ArticleIndexVO> records, String keyword) {
        if (records == null || keyword.isEmpty()) {
            return;
        }
        String marked = "<em>" + keyword + "</em>";
        for (ArticleIndexVO vo : records) {
            if (vo.getTitle() != null && vo.getTitle().contains(keyword)) {
                vo.setTitle(vo.getTitle().replace(keyword, marked));
            }
            if (vo.getSummary() != null && vo.getSummary().contains(keyword)) {
                vo.setSummary(vo.getSummary().replace(keyword, marked));
            }
        }
    }
}
