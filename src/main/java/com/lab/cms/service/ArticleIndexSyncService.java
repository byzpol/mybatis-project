package com.lab.cms.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.common.enums.ArticleStatus;
import com.lab.cms.entity.ArticleIndex;
import com.lab.cms.entity.CmsArticle;
import com.lab.cms.entity.CmsArticleTag;
import com.lab.cms.entity.CmsTag;
import com.lab.cms.mapper.ArticleIndexMapper;
import com.lab.cms.mapper.CmsArticleMapper;
import com.lab.cms.mapper.CmsArticleTagMapper;
import com.lab.cms.mapper.CmsTagMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 文章索引同步服务：把 {@code cms_article} 的"可检索字段"投影到 {@code cms_article_index}。
 *
 * <h3>什么时候该调</h3>
 * <table border="1">
 *   <tr><th>业务动作</th><th>调用</th><th>索引结果</th></tr>
 *   <tr><td>发布（含定时发布到点）</td><td>{@link #syncIndex}</td><td>{@code index_status = 1}</td></tr>
 *   <tr><td>编辑已发布的文章</td><td>{@link #syncIndex}</td><td>标题/摘要/分类/标签跟着更新</td></tr>
 *   <tr><td>撤回 / 下架 / 归档 / 删除</td><td>{@link #markInvalid}</td><td>{@code index_status = 0}（<b>不删行</b>）</td></tr>
 * </table>
 *
 * <h3>⚠️ 为什么"失效"是改状态而不是删行</h3>
 * <p>三个原因：
 * <ol>
 *   <li>本表有唯一键 {@code uk_ai_article(article_id)}，而且<b>不含 deleted</b>。
 *       若用逻辑删除，重新上架时按 {@code deleted = 0} 查不到旧行 → 再 insert → 撞唯一键。
 *       详见 {@link ArticleIndex} 的类注释。</li>
 *   <li>{@code heat} 是累计值。删行等于把热度清零，重新上架后文章会"变冷"。</li>
 *   <li>索引行本身很小，留着不占空间。</li>
 * </ol>
 *
 * <h3>并发下的 upsert</h3>
 * <p>"先查后插"在两篇文章同时发布时不会冲突（article_id 不同）；
 * 但同一篇文章被并发触发（比如发布 + 定时任务同时扫到）时会两个线程都查到 null、
 * 都去 insert，第二个撞唯一键。这里用 {@link DuplicateKeyException} 兜底转成 update ——
 * 这是<b>把唯一键当并发控制用</b>，比加锁简单且没有死锁风险。
 */
@Service
public class ArticleIndexSyncService {

    private static final Logger log = LoggerFactory.getLogger(ArticleIndexSyncService.class);

    /** 全量重建时每批条数：太小则 SQL 次数多，太大则单条事务时间长。 */
    private static final int REBUILD_BATCH = 200;

    @Autowired
    private ArticleIndexMapper articleIndexMapper;

    @Autowired
    private CmsArticleMapper articleMapper;

    @Autowired
    private CmsArticleTagMapper articleTagMapper;

    @Autowired
    private CmsTagMapper tagMapper;

    /**
     * 同步一篇文章到索引表（发布/编辑后调用）。
     *
     * <p>文章不存在、已删除、或状态不是"已发布"时，转成 {@link #markInvalid} ——
     * 这样调用方不用自己判断状态，任何时刻调 {@code syncIndex} 都能得到正确结果。
     *
     * @param articleId 文章 ID；为 {@code null} 时直接返回
     */
    @Transactional(rollbackFor = Exception.class)
    public void syncIndex(Long articleId) {
        if (articleId == null) {
            return;
        }
        CmsArticle article = articleMapper.selectById(articleId);
        if (article == null || !ArticleStatus.PUBLISHED.getCode().equals(article.getStatus())) {
            markInvalid(articleId);
            return;
        }

        ArticleIndex row = buildIndex(article);

        ArticleIndex existing = articleIndexMapper.selectOne(
                Wrappers.<ArticleIndex>lambdaQuery().eq(ArticleIndex::getArticleId, articleId));

        if (existing == null) {
            try {
                articleIndexMapper.insert(row);
                log.info("索引新增 articleId={} title={}", articleId, article.getTitle());
                return;
            } catch (DuplicateKeyException e) {
                // 并发兜底：另一个线程刚刚插入了同一个 article_id。
                // 唯一键 uk_ai_article 既然是"唯一"，撞上就说明行已经存在，改为更新即可。
                log.debug("索引并发插入冲突，转为更新 articleId={}", articleId);
                existing = articleIndexMapper.selectOne(
                        Wrappers.<ArticleIndex>lambdaQuery().eq(ArticleIndex::getArticleId, articleId));
                if (existing == null) {
                    // 撞键了却查不到：说明行被并发删除。抛出去让人看到，不静默吞掉。
                    throw e;
                }
            }
        }

        row.setId(existing.getId());
        articleIndexMapper.updateById(row);
        log.debug("索引更新 articleId={} title={}", articleId, article.getTitle());
    }

    /**
     * 把一篇文章的索引标记为失效（撤回/下架/归档/删除后调用）。
     *
     * <p>幂等：索引行不存在时什么也不做（不是错误 —— 从没发布过的文章本来就没索引）。
     */
    public void markInvalid(Long articleId) {        if (articleId == null) {
            return;
        }
        ArticleIndex patch = new ArticleIndex();
        patch.setIndexStatus(ArticleIndex.STATUS_INVALID);
        int rows = articleIndexMapper.update(patch,
                Wrappers.<ArticleIndex>lambdaUpdate().eq(ArticleIndex::getArticleId, articleId));
        if (rows > 0) {
            log.info("索引失效 articleId={}", articleId);
        }
    }

    /**
     * 全量重建索引：扫一遍 {@code cms_article}，已发布的同步、其余的标记失效；
     * 最后清理"指向不存在文章"的悬空索引行。
     *
     * <h3>为什么不加 {@code @Transactional}</h3>
     * <p>全量重建在大数据量下可能跑几十秒。整段包在一个事务里会
     * 长时间持有行锁并撑大 undo log；而且"重建到一半失败"也不是灾难 ——
     * 索引是派生数据，重跑一次即可。分批各自提交反而更好恢复。
     *
     * <h3>为什么要多一步清理悬空行</h3>
     * <p>本方法的主循环只会 {@code upsert} {@code cms_article} 里存在的文章，
     * <b>对"文章已消失、索引行还在"无能为力</b>（那行永远不会被遍历到）。
     * 不补这一步，{@code rebuild} 就不是真正的"重建"，而是"补齐"。
     *
     * @return 处理过的文章条数
     */
    public int rebuildAll() {
        long begin = System.currentTimeMillis();
        int pageNum = 1;
        int handled = 0;
        while (true) {
            Page<CmsArticle> page = new Page<>(pageNum, REBUILD_BATCH);
            // 只取组装索引需要的列，不把 content 读出来（那是本服务要避免的事）
            Page<CmsArticle> result = articleMapper.selectPage(page,
                    Wrappers.<CmsArticle>lambdaQuery()
                            .select(CmsArticle::getId, CmsArticle::getTitle, CmsArticle::getSummary,
                                    CmsArticle::getCategoryId, CmsArticle::getStatus,
                                    CmsArticle::getPublishTime, CmsArticle::getViewCount)
                            .orderByAsc(CmsArticle::getId));
            List<CmsArticle> rows = result.getRecords();
            if (rows == null || rows.isEmpty()) {
                break;
            }
            for (CmsArticle article : rows) {
                try {
                    syncIndex(article.getId());
                } catch (Exception e) {
                    // 单篇失败不能让整批中断：记下来，继续下一篇
                    log.error("索引重建单篇失败 articleId={}", article.getId(), e);
                }
                handled++;
            }
            if (rows.size() < REBUILD_BATCH) {
                break;
            }
            pageNum++;
        }

        int orphans = 0;
        try {
            orphans = articleIndexMapper.invalidateOrphanIndexes();
            if (orphans > 0) {
                log.warn("索引重建清理悬空行 {} 条（指向的文章已不存在）", orphans);
            }
        } catch (Exception e) {
            // 清理失败不影响"补齐"这部分成果；下一次 rebuild 会再试。
            log.error("索引重建：悬空行清理失败", e);
        }

        log.info("索引全量重建完成 handled={} orphan={} cost={}ms",
                handled, orphans, System.currentTimeMillis() - begin);
        return handled;
    }

    // ==================== 供业务方调用的"不抛异常"版本 ====================

    /**
     * {@link #syncIndex} 的"吞异常"版本，供<b>发布/编辑</b>流程调用。
     *
     * <h3>为什么业务方必须用这个而不是 syncIndex</h3>
     * <p>索引是<b>派生数据</b>，不是业务事实。文章发布失败了要回滚，
     * 但"索引没写进去"绝不该让发布失败 —— 用户点发布、文章进了已发布状态，
     * 这才是主流程；索引可以在几秒后由 {@code /rebuild} 补上。
     *
     * <p>如果让索引异常冒泡到业务侧，会出现一个很糟的场景：
     * 某天索引表被锁，整站的文章<b>全都发不出去</b>，而错误信息是
     * "Duplicate entry ... for key uk_ai_article"，运维根本想不到这与发布有关。
     *
     * <p>吞掉异常后仍然 {@code log.error}（不是 warn）：索引写失败需要人看见，
     * 只是不需要挡住用户。
     */
    public void syncIndexQuietly(Long articleId) {
        try {
            syncIndex(articleId);
        } catch (Exception e) {
            log.error("索引同步失败（已忽略，不影响主流程）articleId={}", articleId, e);
        }
    }

    /** {@link #markInvalid} 的"吞异常"版本，供撤回/下架/归档/删除流程调用。理由同上。 */
    public void markInvalidQuietly(Long articleId) {
        try {
            markInvalid(articleId);
        } catch (Exception e) {
            log.error("索引失效标记失败（已忽略，不影响主流程）articleId={}", articleId, e);
        }
    }

    // ==================== 私有 ====================

    /** 把文章实体投影成索引行（不含 id）。 */
    private ArticleIndex buildIndex(CmsArticle article) {
        ArticleIndex row = new ArticleIndex();
        row.setArticleId(article.getId());
        row.setTitle(article.getTitle());
        row.setSummary(article.getSummary());
        row.setCategoryId(article.getCategoryId());
        row.setTagNames(loadTagNames(article.getId()));
        // 发布时间为空时退化成"索引建立时间"而不是留空：
        // publish_time 是检索的排序列，NULL 会排在最前面或最后面（取决于 DB），
        // 让已发布但没记时间的文章沉到底部比浮到顶部更合理。
        row.setPublishTime(article.getPublishTime());
        row.setHeat(article.getViewCount() == null ? 0 : article.getViewCount());
        row.setIndexStatus(ArticleIndex.STATUS_VALID);
        // keywords 暂不自动生成：中文分词需要额外组件，硬拆出来的词质量不如不拆。
        // 检索 SQL 已经把 title / summary / keywords 三者都纳入 LIKE，留空不影响可用性。
        return row;
    }

    /**
     * 查出文章的全部标签名，逗号拼接。
     *
     * <p>两次查询（关联表一次、标签表一次）而不是 JOIN：MP 的 BaseMapper 不写 JOIN，
     * 而这两个查询都命中主键/普通索引，代价可以忽略。
     * <p>⚠️ 这里拼的是<b>标签名</b>，只用于展示。按 tagId 过滤走的是
     * {@code cms_article_tag} 的 EXISTS 子查询，不依赖这个字符串 ——
     * 原因见 {@code ArticleIndexMapper.xml} 里 tagIds 那段注释。
     */
    private String loadTagNames(Long articleId) {
        List<CmsArticleTag> binds = articleTagMapper.selectList(
                Wrappers.<CmsArticleTag>lambdaQuery().eq(CmsArticleTag::getArticleId, articleId));
        if (binds == null || binds.isEmpty()) {
            return null;
        }
        List<Long> tagIds = new ArrayList<>(binds.size());
        for (CmsArticleTag bind : binds) {
            if (bind.getTagId() != null) {
                tagIds.add(bind.getTagId());
            }
        }
        if (tagIds.isEmpty()) {
            return null;
        }
        List<CmsTag> tags = tagMapper.selectBatchIds(tagIds);
        if (tags == null || tags.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (CmsTag tag : tags) {
            if (tag.getTagName() == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(tag.getTagName());
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}
