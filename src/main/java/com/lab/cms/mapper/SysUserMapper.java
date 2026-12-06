package com.lab.cms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.lab.cms.dto.UserQueryDTO;
import com.lab.cms.entity.SysUser;
import com.lab.cms.vo.UserRolePairVO;
import com.lab.cms.vo.UserVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 用户 Mapper。
 *
 * <h3>方法分组</h3>
 * <ul>
 *   <li>登录用：{@link #selectByUsername}、{@link #selectRoleCodesByUserId}、
 *       {@link #selectPermissionCodesByUserId} —— 三表关联 + GROUP_CONCAT，一次查出角色/权限</li>
 *   <li>管理用：{@link #selectUserPage}（多表关联 + 数据权限过滤）、
 *       {@link #selectRoleNamesByUserIds}（一页用户只查一次角色名，避免 N+1）</li>
 * </ul>
 *
 * <p>SQL 全部写在 {@code resources/com/lab/cms/mapper/SysUserMapper.xml}。
 * ⚠️ 手写 SQL 必须自己加 {@code deleted = 0}：MP 的 {@code @TableLogic}
 * 只对自动生成的 SQL 生效，XML 是原样执行的。
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    /**
     * 按用户名查用户（含 BCrypt 密文，供登录比对）。
     */
    SysUser selectByUsername(@Param("username") String username);

    /**
     * 查用户的角色码列表。
     *
     * <h3>⚠️ 为什么返回 List 而不是 GROUP_CONCAT 拼成的字符串</h3>
     * <p>MySQL 的 {@code group_concat_max_len} 默认只有 1024 字节，超长会被<b>静默截断</b>。
     * 本工程实测踩到了：66 个权限码拼成字符串后长度正好是 1024，
     * 结果 admin 的权限集只有 63 个 —— 少掉的三个权限不会报错，只会表现为"某些接口莫名 403"。
     * 因此登录路径改为"返回多行、在 Java 侧聚合"，彻底绕开这个上限。
     */
    List<String> selectRoleCodesByUserId(@Param("userId") Long userId);

    /**
     * 查用户的权限码列表（同上，理由见 {@link #selectRoleCodesByUserId}）。
     */
    List<String> selectPermissionCodesByUserId(@Param("userId") Long userId);

    /**
     * 用户分页查询（联表部门 + 数据权限过滤）。
     *
     * @param page       分页参数（MP 要求 IPage 作为第一个参数）
     * @param q          查询条件
     * @param deptIds    数据权限允许的部门ID列表（null/空 表示不按部门过滤）
     * @param selfOnly   是否只看本人（对应「仅本人」档位）
     * @param selfUserId 当前用户ID（selfOnly=true 时生效）
     */
    IPage<UserVO> selectUserPage(IPage<UserVO> page,
                                 @Param("q") UserQueryDTO q,
                                 @Param("deptIds") List<Long> deptIds,
                                 @Param("selfOnly") boolean selfOnly,
                                 @Param("selfUserId") Long selfUserId);

    /**
     * 批量查"用户ID → 角色名"，供列表页一次性填充角色名。
     */
    List<UserRolePairVO> selectRoleNamesByUserIds(@Param("userIds") List<Long> userIds);

    /**
     * 导出用查询：与分页共用同一套筛选条件与数据权限，不分页、固定顺序、带行数上限。
     *
     * @param limit 最大行数（写成 SQL 的 LIMIT，而不是查全表再截断）
     */
    List<UserVO> selectUserExport(@Param("q") UserQueryDTO q,
                                  @Param("deptIds") List<Long> deptIds,
                                  @Param("selfOnly") boolean selfOnly,
                                  @Param("selfUserId") Long selfUserId,
                                  @Param("limit") int limit);
}
