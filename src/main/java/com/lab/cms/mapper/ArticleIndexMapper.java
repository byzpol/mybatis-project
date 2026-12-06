package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.dto.ArticleSearchDTO;
import com.lab.cms.entity.ArticleIndex;
import com.lab.cms.vo.ArticleIndexVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 检索索引 Mapper。
 *
 * <p>通用增删改查走 {@link BaseMapper}（同步服务用 {@code selectOne}/{@code insert}/{@code updateById}），
 * 两条复杂查询写在 {@code resources/com/lab/cms/mapper/ArticleIndexMapper.xml}。
 *
 * <h3>⚠️ 手写 XML 必须自己写 {@code deleted = 0}</h3>
 * <p>MP 的 {@code @TableLogic} 只对 {@code BaseMapper} 生成的方法生效，
 * 手写 XML 是原样执行的。本接口的两个查询都显式带了 {@code a.deleted = 0}，
 * 这就是原因。
 *
 * <h3>为什么检索条件不写成 MP 的 LambdaQueryWrapper</h3>
 * <p>三个原因：
 * <ol>
 *   <li>要 JOIN 三张表（{@code cms_article} 取作者、{@code cms_category} 取分类名），
 *       Wrapper 拼不出 JOIN；</li>
 *   <li>标签要用 {@code FIND_IN_SET} 批量 OR，Wrapper 里写起来是 {@code or().apply(...)} 的泥潭；</li>
 *   <li>分页要由 MP 插件改写 SQL（{@code IPage} 参数），手写 XML + {@link Page} 参数是官方支持的方式。</li>
 * </ol>
 */
@Mapper
public interface ArticleIndexMapper extends BaseMapper<ArticleIndex> {

    /**
     * 多条件检索。分页由 MP 分页插件在外层拼 {@code LIMIT}。
     *
     * <p>JOIN 只关联 {@code cms_article}（取作者、状态）与 {@code sys_user}（取作者名）
     * 两张小表，<b>不把 {@code cms_article.content} 带出来</b> —— 那是本表存在的意义。
     */
    IPage<ArticleIndexVO> selectSearchPage(Page<ArticleIndexVO> page,
                                           @Param("q") ArticleSearchDTO query);

    /**
     * 批量补作者名，避免列表逐条回查（N+1）。
     * <p>当前 {@code selectSearchPage} 已经 JOIN 出了 {@code author_name}，
     * 本方法保留给"只拿到文章 ID 列表、需要补作者"的场景（如收藏夹、推荐位）。
     */
    List<ArticleIndexVO> selectAuthorsByArticleIds(@Param("ids") List<Long> articleIds);

    /**
     * 把"指向不存在文章"的索引行标记为失效，返回处理行数。
     *
     * <h3>为什么需要这一步</h3>
     * <p>{@code rebuildAll} 的做法是"遍历 {@code cms_article}，逐篇 upsert 索引"。
     * 这个做法<b>只能修正已有文章的索引，不能清理文章已经消失的索引行</b>。
     * 于是只要出现过"文章被物理删除 / 测试清表 / 手工删数据"，索引表就会留下悬空行，
     * 而 {@code rebuild} 作为唯一的兜底手段却修不掉它 —— 兜底手段修不掉唯一的兜底对象，这不行。
     *
     * <p>检索 SQL 用 {@code INNER JOIN} 已经能挡住这些行（用户搜不到），
     * 但它们在表里会一直占空间、一直参与 FULLTEXT 扫描，而且让"索引是否干净"无法自查。
     *
     * <h3>为什么用 UPDATE JOIN 而不是先查再改</h3>
     * <p>一次 SQL 扫完，不用把 ID 拉到应用层。{@code a.id IS NULL} 只会出现在
     * {@code LEFT JOIN} 找不到右表行时，语义精确。
     */
    int invalidateOrphanIndexes();
}
