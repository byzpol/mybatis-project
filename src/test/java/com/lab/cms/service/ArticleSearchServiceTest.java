package com.lab.cms.service;

import com.lab.cms.common.result.PageResult;
import com.lab.cms.config.SpringConfig;
import com.lab.cms.dto.ArticleSearchDTO;
import com.lab.cms.vo.ArticleIndexVO;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 【S25 / 阶段 3-D】文章检索域的业务规则测试（真库，事务内回滚）。
 *
 * <h3>本类钉住的是 D 原实现里 5 个"跑不通"的 bug</h3>
 * <p>这些 bug 的共同点：<b>编译期完全看不出来，只有真机运行时才暴露</b>。
 * 每条都配一个回归用例，防止将来"顺手优化"时把它们改回去：
 * <ol>
 *   <li>{@code sys_user.real_name} 在本工程不存在（真实列是 {@code nickname}）——
 *       {@link #testAuthorNameComesFromNickname()}；</li>
 *   <li>{@code tag_names} 存的是名字，按 tagId 用 {@code FIND_IN_SET} 恒不命中 ——
 *       {@link #testTagFilterGoesThroughRelationTable()}；</li>
 *   <li>手写 XML 缺 {@code deleted = 0}，已删文章会被搜出来 ——
 *       {@link #testArticleLogicallyDeletedNotSearchable()} 与
 *       {@link #testDeletedIndexRowNotSearchable()}；</li>
 *   <li>默认"近 30 天"让老文章搜不到 —— {@link #testOldArticleStillSearchable()}；</li>
 *   <li>索引行没有 {@code index_status}，无法表达"失效" ——
 *       {@link #testInvalidIndexNotSearchable()}。</li>
 * </ol>
 *
 * <h3>⚠️ 用例为什么都必须"插真文章 + 插索引"</h3>
 * <p>检索 SQL 用的是 <b>INNER JOIN {@code cms_article}</b>：
 * 索引行必须对应一篇"存在的、未删除的"文章，否则不返回。
 * <p>这是合并时的一条修正 —— D 原实现用的是 {@code LEFT JOIN}，
 * 那会让"文章已删但索引还在"的行继续出现在检索结果里
 * （LEFT JOIN 不会因为右表匹配不上就丢掉左表的行）。
 * 一开始本类的用例只插索引行不插文章，恰好把这个 bug 盖住了；
 * 改成 INNER JOIN 之后，用例必须造完整数据才符合真实语义。
 *
 * <h3>⚠️ 为什么用自增 id 而不是自己造大数字</h3>
 * <p>{@code cms_article.id} 是 {@code AUTO_INCREMENT}。手插一个 9 亿的 id
 * 会把表的自增计数器推到 9 亿，而 <b>事务回滚不会让 AUTO_INCREMENT 回退</b> ——
 * 跑一次测试就把开发库的自增序列打飞了。
 * 所以这里一律让数据库自己生成 id，再用 {@code LAST_INSERT_ID()} 取回
 * （同一事务内同一连接，取得到）。
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(classes = SpringConfig.class)
@Transactional
public class ArticleSearchServiceTest {

    @Autowired
    private ArticleSearchService articleSearchService;

    @Autowired
    private ArticleIndexSyncService articleIndexSyncService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    private JdbcTemplate jdbc() {
        if (jdbc == null) {
            jdbc = new JdbcTemplate(dataSource);
        }
        return jdbc;
    }

    /** 唯一关键字，保证只命中本用例插入的行。 */
    private String uniqueKey(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * 插一篇最小可检索的文章（状态=已发布），返回自增 ID。
     *
     * @param title    标题
     * @param authorId 作者 ID；传 null 时用 1
     */
    private long insertArticle(String title, Long authorId) {
        jdbc().update(
                "INSERT INTO cms_article " +
                        "(title, summary, content, category_id, status, author_id, view_count, version, " +
                        " create_time, update_time, deleted) " +
                        "VALUES (?, NULL, '', NULL, 5, ?, 0, 0, NOW(), NOW(), 0)",
                title, authorId == null ? 1L : authorId);
        return jdbc().queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long insertArticle(String title) {
        return insertArticle(title, null);
    }

    /**
     * 插文章 + 插索引，返回文章 ID。
     *
     * @param indexStatus 0 失效 / 1 有效；null 当 1
     * @param heat        热度；null 当 0
     */
    private long insertArticleAndIndex(String title, String summary, Integer indexStatus,
                                       Integer heat, LocalDateTime publishTime) {
        long articleId = insertArticle(title);
        jdbc().update(
                "INSERT INTO cms_article_index " +
                        "(article_id, title, summary, keywords, category_id, tag_names, publish_time, heat, " +
                        " index_status, create_time, update_time, deleted) " +
                        "VALUES (?, ?, ?, NULL, NULL, NULL, ?, ?, ?, NOW(), NOW(), 0)",
                articleId, title, summary, publishTime,
                heat == null ? 0 : heat, indexStatus == null ? 1 : indexStatus);
        return articleId;
    }

    // ==================== 一、基本检索 ====================

    /** 关键字命中标题，并且标题里被插入了 {@code <em>} 高亮标记。 */
    @Test
    public void testKeywordMatchesTitleAndGetsHighlighted() {
        String kw = uniqueKey("检索词");
        long articleId = insertArticleAndIndex("关于 " + kw + " 的说明", "摘要里也提一下 " + kw,
                1, 10, LocalDateTime.now());

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);

        PageResult<ArticleIndexVO> page = articleSearchService.searchPage(dto);

        assertEquals("应只命中本用例插入的 1 条", Long.valueOf(1L), page.getTotal());
        ArticleIndexVO vo = page.getRecords().get(0);
        assertEquals(Long.valueOf(articleId), vo.getArticleId());
        assertTrue("标题应带高亮标记", vo.getTitle().contains("<em>" + kw + "</em>"));
        assertTrue("摘要也应带高亮标记", vo.getSummary().contains("<em>" + kw + "</em>"));
    }

    /** 搜不到时返回空分页，<b>不是</b>抛异常或 null。 */
    @Test
    public void testEmptyResultReturnsEmptyPageNotError() {
        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword("绝对不可能存在的词-" + UUID.randomUUID());

        PageResult<ArticleIndexVO> page = articleSearchService.searchPage(dto);

        assertNotNull("空结果也必须是 PageResult 对象", page);
        assertEquals(Long.valueOf(0L), page.getTotal());
        assertTrue(page.getRecords().isEmpty());
    }

    /** 页大小上限 100：传 9999 也只能拿 100。 */
    @Test
    public void testPageSizeCappedAtHundred() {
        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setPageSize(9999);

        PageResult<ArticleIndexVO> page = articleSearchService.searchPage(dto);

        assertTrue("页大小必须被夹到 100 以内", page.getSize() <= 100L);
    }

    /** 页码 < 1 时按第 1 页处理，不报错。 */
    @Test
    public void testPageNumBelowOneFallsBackToFirstPage() {
        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setPageNum(0);
        dto.setPageSize(5);

        PageResult<ArticleIndexVO> page = articleSearchService.searchPage(dto);

        assertEquals("页码 0 应回落到第 1 页", Long.valueOf(1L), page.getCurrent());
    }

    // ==================== 二、P-D4：不默认砍 30 天 ====================

    /**
     * 一年前的文章仍然能被搜到。
     *
     * <p>D 原实现会补 {@code beginTime = now - 30d}，这条用例在那种实现下会失败 ——
     * 这正是它存在的意义。
     */
    @Test
    public void testOldArticleStillSearchable() {
        String kw = uniqueKey("老文章");
        insertArticleAndIndex("一年前写的 " + kw, "旧内容", 1, 1, LocalDateTime.now().minusYears(1));

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);

        assertEquals("一年前的文章必须仍然可检索（不默认砍 30 天）",
                Long.valueOf(1L), articleSearchService.searchPage(dto).getTotal());
    }

    // ==================== 三、P-D3 / P-D5：失效与删除 ====================

    /** {@code index_status = 0} 的索引行不应出现在结果里。 */
    @Test
    public void testInvalidIndexNotSearchable() {
        String kw = uniqueKey("失效");
        insertArticleAndIndex("已下架的 " + kw, null, 0, 5, LocalDateTime.now());

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);

        assertEquals("index_status=0 的索引必须搜不到",
                Long.valueOf(0L), articleSearchService.searchPage(dto).getTotal());
    }

    /** {@code deleted = 1} 的索引行不应出现在结果里（手写 XML 必须自己写逻辑删除条件）。 */
    @Test
    public void testDeletedIndexRowNotSearchable() {
        String kw = uniqueKey("已删索引");
        long articleId = insertArticleAndIndex("已删的 " + kw, null, 1, 5, LocalDateTime.now());
        jdbc().update("UPDATE cms_article_index SET deleted = 1 WHERE article_id = ?", articleId);

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);

        assertEquals("逻辑删除的索引行必须搜不到",
                Long.valueOf(0L), articleSearchService.searchPage(dto).getTotal());
    }

    // ==================== 四、P-D1：作者名走 nickname ====================

    /**
     * 作者名取自 {@code sys_user.nickname}，不是 {@code real_name}。
     *
     * <p>这条用例在 D 原实现下会直接 500（{@code Unknown column 'u.real_name'}），
     * 而不是断言失败 —— 因为 SQL 根本执行不了。
     */
    @Test
    public void testAuthorNameComesFromNickname() {
        String kw = uniqueKey("作者");
        String nickname = "昵称-" + UUID.randomUUID().toString().substring(0, 6);

        jdbc().update(
                "INSERT INTO sys_user (username, password, nickname, status, create_time, update_time, deleted) " +
                        "VALUES (?, 'x', ?, 1, NOW(), NOW(), 0)",
                "u" + UUID.randomUUID().toString().substring(0, 8), nickname);
        Long userId = jdbc().queryForObject(
                "SELECT id FROM sys_user WHERE nickname = ? AND deleted = 0 ORDER BY id DESC LIMIT 1",
                Long.class, nickname);

        long articleId = insertArticle("作者测试 " + kw, userId);
        jdbc().update(
                "INSERT INTO cms_article_index " +
                        "(article_id, title, summary, keywords, category_id, tag_names, publish_time, heat, " +
                        " index_status, create_time, update_time, deleted) " +
                        "VALUES (?, ?, NULL, NULL, NULL, NULL, ?, 3, 1, NOW(), NOW(), 0)",
                articleId, "作者测试 " + kw, LocalDateTime.now());

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);

        PageResult<ArticleIndexVO> page = articleSearchService.searchPage(dto);

        assertEquals(Long.valueOf(1L), page.getTotal());
        assertEquals("作者名必须来自 sys_user.nickname", nickname, page.getRecords().get(0).getAuthorName());
    }

    /**
     * 文章被逻辑删除后，即使索引行仍有效，也不应被搜到。
     *
     * <h3>这条用例是本轮唯一一次"测试先失败、代码后修正"</h3>
     * <p>第一版 SQL 用的是 {@code LEFT JOIN cms_article}，本用例实测
     * <b>expected:0 but was:1</b> —— 因为 LEFT JOIN 不会因为右表匹配不上就丢掉左表的行。
     * 已改成 {@code INNER JOIN}（索引行必须对应一篇存在的文章）。
     */
    @Test
    public void testArticleLogicallyDeletedNotSearchable() {
        String kw = uniqueKey("文章已删");
        long articleId = insertArticleAndIndex("待删 " + kw, null, 1, 3, LocalDateTime.now());
        jdbc().update("UPDATE cms_article SET deleted = 1 WHERE id = ?", articleId);

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);

        assertEquals("文章已逻辑删除时索引不应命中",
                Long.valueOf(0L), articleSearchService.searchPage(dto).getTotal());
    }

    // ==================== 五、P-D2：标签过滤走关联表 ====================

    /**
     * 按 tagId 过滤走 {@code cms_article_tag}，不走 {@code FIND_IN_SET(tagId, tag_names)}。
     *
     * <h3>这条用例复现的是 D 原实现里"永远查不到"的 bug</h3>
     * <p>{@code tag_names} 存的是标签<b>名</b>（如 {@code "标签甲,标签乙"}），
     * 而 {@code FIND_IN_SET(#{tagId}, ...)} 传的是数字主键。
     * 在 D 原实现下，本用例的断言结果会是 0，而不是 1。
     */
    @Test
    public void testTagFilterGoesThroughRelationTable() {
        String kw = uniqueKey("标签");
        long articleId = insertArticleAndIndex("带标签的 " + kw, null, 1, 8, LocalDateTime.now());

        // ⚠️ tag_names 里刻意写"名字"而不是 ID —— 与 D 的表设计一致
        jdbc().update("UPDATE cms_article_index SET tag_names = ? WHERE article_id = ?",
                "标签甲,标签乙", articleId);

        // 关联表里放真正的 tag_id（用一个大数，避免与种子标签冲突）
        long tagId = 800_000_000L + (Math.abs(UUID.randomUUID().getLeastSignificantBits()) % 90_000_000L);
        jdbc().update(
                "INSERT INTO cms_article_tag " +
                        "(article_id, tag_id, bind_by, bind_time, create_time, update_time, deleted) " +
                        "VALUES (?, ?, NULL, NOW(), NOW(), NOW(), 0)",
                articleId, tagId);

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);
        dto.setTagIds(Collections.singletonList(tagId));

        assertEquals("按 tagId 过滤必须命中（走 cms_article_tag）",
                Long.valueOf(1L), articleSearchService.searchPage(dto).getTotal());

        // 反向：换不存在的 tagId，必须 0 条
        ArticleSearchDTO miss = new ArticleSearchDTO();
        miss.setKeyword(kw);
        miss.setTagIds(Arrays.asList(tagId + 1, tagId + 2));
        assertEquals("不存在的 tagId 不应命中",
                Long.valueOf(0L), articleSearchService.searchPage(miss).getTotal());
    }

    // ==================== 六、排序 ====================

    /** {@code sort=heat} 时按热度倒序；其它值按发布时间倒序。 */
    @Test
    public void testSortByHeatPutsHotFirst() {
        String kw = uniqueKey("热度");
        LocalDateTime now = LocalDateTime.now();
        // 冷门那篇发布得更晚：按时间排它在前，按热度排它必须在后
        long coldId = insertArticleAndIndex("冷 " + kw, null, 1, 1, now);
        long hotId = insertArticleAndIndex("热 " + kw, null, 1, 999, now.minusDays(1));

        ArticleSearchDTO byHeat = new ArticleSearchDTO();
        byHeat.setKeyword(kw);
        byHeat.setSort("heat");
        PageResult<ArticleIndexVO> heatPage = articleSearchService.searchPage(byHeat);
        assertEquals(Long.valueOf(2L), heatPage.getTotal());
        assertEquals("按热度排序时 999 热度的那篇必须在第一",
                Long.valueOf(hotId), heatPage.getRecords().get(0).getArticleId());

        ArticleSearchDTO byTime = new ArticleSearchDTO();
        byTime.setKeyword(kw);
        byTime.setSort("publish_time");
        PageResult<ArticleIndexVO> timePage = articleSearchService.searchPage(byTime);
        assertEquals("按时间排序时发布时间更晚的那篇必须在第一",
                Long.valueOf(coldId), timePage.getRecords().get(0).getArticleId());
    }

    /** 传了非法 sort 值不应拼进 SQL，一律退化为按发布时间排序。 */
    @Test
    public void testIllegalSortFallsBackToPublishTime() {
        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setSort("heat; DROP TABLE cms_article_index --");
        dto.setPageSize(1);

        // 不抛异常即通过：排序值是白名单，不是字符串拼接
        assertNotNull(articleSearchService.searchPage(dto));
    }

    // ==================== 七、全量重建 ====================

    /**
     * {@code rebuildAll} 必须顺手清掉"指向不存在文章"的悬空索引行。
     *
     * <h3>这条用例钉住的是一个真实发现</h3>
     * <p>开发库上跑完一轮测试后，{@code cms_article_index} 里有 11 行指向
     * 已被清理掉的 {@code article_id}，其中 10 行 {@code index_status = 1}。
     * <p>原因是 {@code rebuildAll} 的主循环<b>只遍历 {@code cms_article}</b>：
     * 文章不在了，那一行就永远不会被访问，"重建"变成了"补齐"。
     * 于是唯一的兜底手段修不掉它本该负责的那类不一致。
     * <p>检索侧有 {@code INNER JOIN} 挡着，用户搜不到，所以这个问题
     * <b>不会以功能故障的形式暴露，只会以"表越来越大"的形式积累</b>。
     */
    @Test
    public void testRebuildInvalidatesOrphanIndex() {
        // 造一条没有对应文章的索引行。article_id 用 40 亿（列是 bigint unsigned，不能负数）：
        // 真实自增 id 现在才四位数，撞不上；也不会推动 cms_article 的自增序列（只写 cms_article_index）。
        long ghostArticleId = 4_000_000_000L
                + Math.abs(UUID.randomUUID().getLeastSignificantBits() % 1_000_000L);
        jdbc().update(
                "INSERT INTO cms_article_index " +
                        "(article_id, title, summary, keywords, category_id, tag_names, publish_time, heat, " +
                        " index_status, create_time, update_time, deleted) " +
                        "VALUES (?, '悬空索引行', NULL, NULL, NULL, NULL, NOW(), 0, 1, NOW(), NOW(), 0)",
                ghostArticleId);

        Integer before = jdbc().queryForObject(
                "SELECT index_status FROM cms_article_index WHERE article_id = ?", Integer.class, ghostArticleId);
        assertEquals("前提：插入时是有效索引", Integer.valueOf(1), before);

        articleIndexSyncService.rebuildAll();

        Integer after = jdbc().queryForObject(
                "SELECT index_status FROM cms_article_index WHERE article_id = ?", Integer.class, ghostArticleId);
        assertEquals("rebuild 之后悬空行必须被置为失效", Integer.valueOf(0), after);
    }

    /** rebuild 之后，库里每一篇已发布文章都应有有效索引（不依赖之前的状态）。 */
    @Test
    public void testRebuildMakesAllPublishedArticlesSearchable() {
        String kw = uniqueKey("重建");
        insertArticle("重建待覆盖 " + kw);

        articleIndexSyncService.rebuildAll();

        ArticleSearchDTO dto = new ArticleSearchDTO();
        dto.setKeyword(kw);
        assertEquals("rebuild 后新发布的文章必须可被检索",
                Long.valueOf(1L), articleSearchService.searchPage(dto).getTotal());
    }
}
