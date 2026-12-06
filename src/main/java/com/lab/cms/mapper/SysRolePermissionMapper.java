package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lab.cms.entity.SysRolePermission;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 角色-权限关联 Mapper。
 *
 * <p>关联表同样用<b>物理删除</b>（原因见 {@link SysUserRoleMapper} 类注释：
 * 逻辑删除会撞 {@code (role_id, permission_id, deleted)} 联合唯一键）。
 *
 * <p>授权策略是"全量覆盖"：{@code deleteByRoleId} + {@code insertBatch}，
 * 在同一事务里完成。这样"角色最终拥有哪些权限"永远等于工单/请求里的清单，
 * 不会出现"删了一半、插了一半"的中间态（事务保证）。
 */
@Mapper
public interface SysRolePermissionMapper extends BaseMapper<SysRolePermission> {

    /** 查角色已授权的权限ID列表 */
    List<Long> selectPermissionIdsByRoleId(@Param("roleId") Long roleId);

    /** 物理删除角色的全部授权关系 */
    int deleteByRoleId(@Param("roleId") Long roleId);

    /** 统计某权限点被多少角色使用（删除权限点前校验） */
    Long countByPermissionId(@Param("permissionId") Long permissionId);

    /**
     * 批量授权：一条 INSERT 插入 N 行（批量授权的性能落点）。
     *
     * @param operatorId 操作人ID（写进 create_by，保留"谁授的"痕迹）
     */
    int insertBatch(@Param("roleId") Long roleId,
                    @Param("permissionIds") List<Long> permissionIds,
                    @Param("operatorId") Long operatorId,
                    @Param("now") java.time.LocalDateTime now);

    /** 查全部授权关系（权限矩阵用，一次取全量，避免 N 次查询） */
    List<SysRolePermission> selectAllRelations();
}
