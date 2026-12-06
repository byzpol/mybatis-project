package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysUserRole;
import com.lab.cms.vo.TemporaryGrantVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户-角色关联 Mapper。
 *
 * <h3>⚠️ 关联表用物理删除（不是逻辑删除）</h3>
 * <p>联合唯一索引是 {@code (user_id, role_id, deleted)}。如果这里也用逻辑删除，
 * 同一对关系被删两次就会产生两条 {@code deleted=1} 的记录 —— 直接撞唯一键。
 * 因此关联表一律 {@code DELETE FROM}：历史留痕由"审批工单 + 操作日志"承担。
 */
@Mapper
public interface SysUserRoleMapper extends BaseMapper<SysUserRole> {

    /** 查用户持有的角色ID列表 */
    List<Long> selectRoleIdsByUserId(@Param("userId") Long userId);

    /** 物理删除某用户的全部角色关系 */
    int deleteByUserId(@Param("userId") Long userId);

    /** 物理删除某角色的全部用户关系（角色被删时清理） */
    int deleteByRoleId(@Param("roleId") Long roleId);

    /** 统计某角色下的用户数 */
    Long countByRoleId(@Param("roleId") Long roleId);

    /** 统计某用户的角色数 */
    Long countByUserId(@Param("userId") Long userId);

    /**
     * 批量授权（永久）：一条 INSERT 插入 N 行。
     *
     * @param operatorId 操作人ID（写进 create_by，保留"谁授的"痕迹）
     */
    int insertBatch(@Param("userId") Long userId,
                    @Param("roleIds") List<Long> roleIds,
                    @Param("operatorId") Long operatorId,
                    @Param("now") LocalDateTime now);

    /**
     * 批量授权（带有效期）：与 {@link #insertBatch} 相同，额外写入生效/到期时间与来源工单。
     */
    int insertTemporaryBatch(@Param("userId") Long userId,
                             @Param("roleIds") List<Long> roleIds,
                             @Param("startTime") LocalDateTime startTime,
                             @Param("endTime") LocalDateTime endTime,
                             @Param("applyId") Long applyId,
                             @Param("operatorId") Long operatorId,
                             @Param("now") LocalDateTime now);

    /** 查某角色下的用户ID列表（授权/回收后按角色失效鉴权缓存时用） */
    List<Long> selectUserIdsByRoleId(@Param("roleId") Long roleId);

    /**
     * 查已到期的临时授权（{@code end_time <= now}），用于定时回收。
     * <p>走 {@code idx_ur_end_time} 索引，limit 用于分批。
     */
    List<SysUserRole> selectExpired(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 某用户的临时授权清单（带用户名/角色名） */
    List<TemporaryGrantVO> selectTemporaryByUserId(@Param("userId") Long userId,
                                                   @Param("now") LocalDateTime now);

    /** 即将到期的授权（now &lt; end_time &lt;= deadline） */
    List<TemporaryGrantVO> selectExpiringBetween(@Param("now") LocalDateTime now,
                                                 @Param("deadline") LocalDateTime deadline);

    /** 按主键物理删除单行（到期回收用，避免逻辑删除撞唯一键） */
    int deleteRowById(@Param("id") Long id);
}
