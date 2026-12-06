package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.lab.cms.dto.ApplyQueryDTO;
import com.lab.cms.entity.SysApplyApproval;
import com.lab.cms.vo.ApplyStatsVO;
import com.lab.cms.vo.ApplyVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 申请审批 Mapper。
 *
 * <p>工单列表要同时带出"申请人昵称 / 目标用户昵称 / 目标角色名 / 审批人昵称"，
 * 四个名字分别来自 sys_user（两次）、sys_role、sys_user（审批人）——
 * 一条 SQL 四个 LEFT JOIN 解决；否则列表 10 条就是 40 次查询。
 */
@Mapper
public interface SysApplyApprovalMapper extends BaseMapper<SysApplyApproval> {

    /**
     * 工单分页（多表关联）。
     *
     * @param page          分页参数
     * @param q             查询条件
     * @param currentUserId 当前用户ID（onlyMine / onlyTodo 用它）
     * @param superAdmin    是否超管（超管不受 onlyMine 限制，可查全部）
     */
    IPage<ApplyVO> selectApplyPage(IPage<ApplyVO> page,
                                   @Param("q") ApplyQueryDTO q,
                                   @Param("currentUserId") Long currentUserId,
                                   @Param("superAdmin") boolean superAdmin);

    /** 工单详情（同样带四个名字） */
    ApplyVO selectApplyDetailById(@Param("id") Long id);

    /** 审批看板统计（一条 SQL 聚合出各状态/各类型数量） */
    ApplyStatsVO selectStats();

    /**
     * 取某前缀下最大的工单号（如 {@code AP20261110} → {@code AP202611100003}）。
     * <p>用于生成当日流水号，避免并发下工单号重复。
     */
    String selectMaxApplyNoByPrefix(@Param("prefix") String prefix);
}
