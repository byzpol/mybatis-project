package com.cms.controller;

import com.cms.annotation.RequirePermission;
import com.cms.common.result.Result;
import com.cms.dto.ArticleTagBindDTO;
import com.cms.dto.ArticleTagUnbindDTO;
import com.cms.entity.Tag;
import com.cms.service.ArticleTagService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;
import java.util.Map;

/**
 * 文章-标签关联接口。
 *
 * <p>统一前缀 /api/article-tag，提供打标、解绑与文章标签查询。</p>
 */
@RestController
@RequestMapping("/api/article-tag")
public class ArticleTagController {

    private final ArticleTagService articleTagService;

    public ArticleTagController(ArticleTagService articleTagService) {
        this.articleTagService = articleTagService;
    }

    /** 批量打标 */
    @PostMapping("/bind")
    @RequirePermission("tag:bind")
    public Result<Void> bind(@Valid @RequestBody ArticleTagBindDTO dto) {
        articleTagService.bind(dto);
        return Result.success();
    }

    /** 解绑单个标签 */
    @PostMapping("/unbind")
    @RequirePermission("tag:bind")
    public Result<Void> unbind(@Valid @RequestBody ArticleTagUnbindDTO dto) {
        articleTagService.unbind(dto);
        return Result.success();
    }

    /** 查询文章已绑定的标签 */
    @GetMapping("/tags/{articleId}")
    @RequirePermission("tag:view")
    public Result<List<Tag>> listTags(@PathVariable Long articleId) {
        return Result.success(articleTagService.listTagsByArticle(articleId));
    }

    /** 批量查询多篇文章标签并分组（N+1 治理，供文章列表页使用） */
    @PostMapping("/map")
    @RequirePermission("tag:view")
    public Result<Map<Long, List<Tag>>> mapByArticles(@RequestBody List<Long> articleIds) {
        return Result.success(articleTagService.mapTagsByArticles(articleIds));
    }
}
