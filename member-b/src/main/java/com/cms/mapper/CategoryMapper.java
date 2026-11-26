package com.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cms.entity.Category;
import org.apache.ibatis.annotations.Mapper;

/**
 * 分类数据访问接口。
 *
 * <p>继承 {@link BaseMapper} 即拥有单表 CRUD、批量、分页等通用能力，
 * 无需手写 XML；树查询、占用校验等自定义方法在后续任务中补充。</p>
 */
@Mapper
public interface CategoryMapper extends BaseMapper<Category> {
}
