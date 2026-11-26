package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.NotNull;
import java.io.Serializable;
import java.util.List;

/**
 * 文章批量打标请求 DTO。
 *
 * <p>一次提交一组标签ID，后端逐个校验并幂等绑定，已绑定的自动跳过。</p>
 */
@Data
public class ArticleTagBindDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 文章ID */
    @NotNull(message = "文章ID不能为空")
    private Long articleId;

    /** 待绑定标签ID集合 */
    @NotEmpty(message = "标签ID集合不能为空")
    private List<Long> tagIds;
}
