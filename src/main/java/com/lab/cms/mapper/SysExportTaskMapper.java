package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysExportTask;
import org.apache.ibatis.annotations.Mapper;

/**
 * 导出任务 Mapper（分页与条件查询由 MyBatis-Plus 的条件构造器完成，无需手写 XML）。
 */
@Mapper
public interface SysExportTaskMapper extends BaseMapper<SysExportTask> {
}
