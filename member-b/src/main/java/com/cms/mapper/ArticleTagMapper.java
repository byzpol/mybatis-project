package com.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cms.entity.ArticleTag;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文章-标签关联数据访问接口。
 */
@Mapper
public interface ArticleTagMapper extends BaseMapper<ArticleTag> {
}
