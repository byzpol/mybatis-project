package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import com.lab.cms.base.BaseController;
import com.lab.cms.common.enums.OperType;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.common.result.Result;
import com.lab.cms.dto.ArticleSearchDTO;
import com.lab.cms.service.ArticleIndexSyncService;
import com.lab.cms.service.ArticleSearchService;
import com.lab.cms.vo.ArticleIndexVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文章检索接口。{@code BASE = /api/v1/search}，<b>2 个端点</b>。
 *
 * <h3>这是总纲验收第 8 条的唯一判据</h3>
 * <p>{@code GET /api/v1/search/article?keyword=xxx} 必须能搜到已发布的文章。
 *
 * <h3>权限码为什么是 {@code article:view} 而不是新建 {@code search:view}</h3>
 * <p>检索的对象就是文章，能看文章的人就能搜文章。<b>不新增权限码</b>的理由：
 * 每多一个权限码，就要在 4 个角色上重新授权一次（{@code sys_role_permission} 从
 * 53 条变成 54 条 × N 个角色），而它表达的权限与 {@code article:view} 完全重合 ——
 * 那是纯粹的维护成本。
 * <p>反过来，{@code /rebuild} 是运维动作（会把整张索引表重写一遍），
 * 用 {@code system:cache:manage}：它已经存在、只授给了 ROLE_ADMIN、
 * 语义上同属"重建派生数据"（与清权限缓存同类）。
 *
 * <h3>检索为什么不加 {@code @OperLog}</h3>
 * <p>检索是高频读操作，一个用户翻 5 页就是 5 条日志，
 * 会把 {@code sys_oper_log} 冲成"检索流水"，真正的写操作反而被淹没。
 * 这与全项目"读接口不记操作日志"的口径一致。
 */
@RestController
@RequestMapping("/api/v1/search")
public class SearchController extends BaseController {

    @Autowired
    private ArticleSearchService articleSearchService;

    @Autowired
    private ArticleIndexSyncService articleIndexSyncService;

    /**
     * 文章检索。{@code GET /api/v1/search/article}，权限 {@code article:view}。
     *
     * <p>参数（全部可选）：{@code keyword / categoryId / tagIds / beginTime / endTime /
     * status / sort / pageNum / pageSize}。
     * <ul>
     *   <li>{@code keyword} 为子串匹配，同时打 title / summary / keywords；</li>
     *   <li>{@code tagIds} 传多个时是"任一命中"（OR），走 {@code cms_article_tag}；</li>
     *   <li>{@code sort=heat} 按热度，其它值按发布时间倒序；</li>
     *   <li>{@code pageSize} 上限 100。</li>
     * </ul>
     * <p>⚠️ <b>不传时间区间时不做时间限制</b>（D 原型默认只搜近 30 天，会让用户
     * 搜不到真实存在的旧文章且无任何提示，已改）。详见 {@code ArticleSearchDTO} 类注释。
     */
    @GetMapping("/article")
    @RequirePermission("article:view")
    public Result<PageResult<ArticleIndexVO>> searchArticle(ArticleSearchDTO query) {
        return Result.success(articleSearchService.searchPage(query));
    }

    /**
     * 全量重建检索索引。{@code POST /api/v1/search/rebuild}，权限 {@code system:cache:manage}。
     *
     * <p>用途：
     * <ul>
     *   <li>首次部署后把已有文章灌进索引；</li>
     *   <li>索引与主表漂移时（比如直接改过库、或同步逻辑改过）的一键修复。</li>
     * </ul>
     * <p>返回处理条数。已发布的同步为有效，其余（草稿/审核中/已下架/已归档）标记失效。
     */
    @PostMapping("/rebuild")
    @RequirePermission("system:cache:manage")
    @OperLog(module = "内容检索", type = OperType.UPDATE, desc = "全量重建检索索引")
    public Result<Integer> rebuild() {
        return Result.success(articleIndexSyncService.rebuildAll());
    }
}
