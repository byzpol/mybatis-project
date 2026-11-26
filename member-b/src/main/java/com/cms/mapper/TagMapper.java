package com.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cms.entity.Tag;
import org.apache.ibatis.annotations.Mapper;

/**
 * 标签数据访问接口。
 */
@Mapper
public interface TagMapper extends BaseMapper<Tag> {
}
