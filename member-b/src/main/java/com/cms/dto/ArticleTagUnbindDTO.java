package com.cms.dto;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.io.Serializable;

/**
 * 文章解绑单个标签请求 DTO。
 */
@Data
public class ArticleTagUnbindDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 文章ID */
    @NotNull(message = "文章ID不能为空")
    private Long articleId;

    /** 标签ID */
    @NotNull(message = "标签ID不能为空")
    private Long tagId;
}
