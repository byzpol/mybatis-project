package com.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cms.entity.CategoryAuditLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 分类审批留痕数据访问接口。
 */
@Mapper
public interface CategoryAuditLogMapper extends BaseMapper<CategoryAuditLog> {
}
