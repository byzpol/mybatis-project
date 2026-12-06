package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysApplyApprovalLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 审批流水 Mapper。
 */
@Mapper
public interface SysApplyApprovalLogMapper extends BaseMapper<SysApplyApprovalLog> {

    /** 查某工单的全部流水（按时间升序，构成时间线） */
    List<SysApplyApprovalLog> selectByApplyId(@Param("applyId") Long applyId);
}
