package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.CmsCategoryAuditLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 分类审批留痕数据访问接口。
 *
 * <p>来源：B 的 {@code com.cms.mapper.CategoryAuditLogMapper}，迁包改名而来。
 *
 * <p>只有 {@code BaseMapper} 的通用方法，没有自定义 SQL —— 审批列表就是
 * "按 audit_result 过滤 + 按 apply_time 排序"两种条件组合，
 * 用 Service 里的 {@code LambdaQueryWrapper} 表达比写 XML 更清楚。
 *
 * <p>⚠️ 这张表<b>没有</b> {@code deleted} 列，MP 的全局逻辑删除在这里不会自动加条件
 * （它按 {@code @TableLogic} 注解的字段判断，本实体没有那个字段）。
 * 因此这里查出来的就是全部数据，不存在"漏写 deleted=0 查到已删记录"的风险。
 */
@Mapper
public interface CmsCategoryAuditLogMapper extends BaseMapper<CmsCategoryAuditLog> {
}
