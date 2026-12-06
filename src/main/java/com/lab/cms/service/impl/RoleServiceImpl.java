package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.enums.DataScopeType;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.config.CurrentUserArgumentResolver;
import com.lab.cms.dto.RoleQueryDTO;
import com.lab.cms.dto.RoleSaveDTO;
import com.lab.cms.entity.SysPermission;
import com.lab.cms.entity.SysRole;
import com.lab.cms.entity.SysUser;
import com.lab.cms.mapper.SysPermissionMapper;
import com.lab.cms.mapper.SysRoleMapper;
import com.lab.cms.mapper.SysRolePermissionMapper;
import com.lab.cms.mapper.SysUserMapper;
import com.lab.cms.mapper.SysUserRoleMapper;
import com.lab.cms.service.PermissionCacheService;
import com.lab.cms.service.RoleService;
import com.lab.cms.vo.RoleVO;
import com.lab.cms.vo.UserVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 角色管理服务实现。
 *
 * <h3>三道保护（都对应真实事故）</h3>
 * <ol>
 *   <li><b>内置角色不可删/不可停用/不可改权限</b>：ROLE_ADMIN 一旦被停用或清空权限，
 *       全系统立刻没有人能做管理操作，只能改库恢复。</li>
 *   <li><b>被持有的角色不可删</b>：否则用户会变成"没有任何角色"的悬空账号，
 *       表现为登录后一片 403。</li>
 *   <li><b>授权后立即失效该角色下所有用户的缓存</b>：这是"权限即时生效"的关键。</li>
 * </ol>
 */
@Service
public class RoleServiceImpl implements RoleService {

    private static final Logger log = LoggerFactory.getLogger(RoleServiceImpl.class);

    @Autowired
    private SysRoleMapper sysRoleMapper;

    @Autowired
    private SysRolePermissionMapper sysRolePermissionMapper;

    @Autowired
    private SysPermissionMapper sysPermissionMapper;

    @Autowired
    private SysUserRoleMapper sysUserRoleMapper;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private PermissionCacheService permissionCacheService;

    @Override
    public PageResult<RoleVO> page(RoleQueryDTO query) {
        query.normalize();
        query.checkSortFieldIn("id", "sort", "create_time");
        if (!query.hasSortField()) {
            query.setSortField("sort");
            query.setSortOrder("asc");
        }
        // 联表/子查询场景下排序列要带别名，避免 "Column 'create_time' is ambiguous"
        Page<RoleVO> mpPage = new Page<>(query.getPage(), query.getSize());
        boolean asc = "asc".equalsIgnoreCase(query.getSortOrder());
        mpPage.addOrder(asc ? OrderItem.asc("r." + query.getSortField())
                : OrderItem.desc("r." + query.getSortField()));
        IPage<RoleVO> page = sysRoleMapper.selectRolePage(mpPage, query);
        page.getRecords().forEach(vo -> vo.setDataScopeDesc(DataScopeType.of(vo.getDataScope()).getDesc()));
        return PageResult.of(page);
    }

    @Override
    public List<RoleVO> listAll() {
        List<SysRole> roles = sysRoleMapper.selectList(new QueryWrapper<SysRole>()
                .eq("status", 1)
                .orderByAsc("sort"));
        return roles.stream().map(this::toVO).collect(Collectors.toList());
    }

    @Override
    public RoleVO detail(Long id) {
        return toVO(requireRole(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(RoleSaveDTO dto) {
        Long sameCode = sysRoleMapper.selectCount(new QueryWrapper<SysRole>()
                .eq("role_code", dto.getRoleCode()));
        if (sameCode != null && sameCode > 0) {
            throw new BusinessException(ErrorCode.DATA_ALREADY_EXIST, "角色编码已存在：" + dto.getRoleCode());
        }
        SysRole role = new SysRole();
        role.setRoleCode(dto.getRoleCode());
        role.setRoleName(dto.getRoleName());
        role.setDescription(dto.getDescription());
        role.setDataScope(dto.getDataScope() == null ? DataScopeType.SELF.getCode() : dto.getDataScope());
        role.setSort(dto.getSort() == null ? 0 : dto.getSort());
        role.setStatus(dto.getStatus() == null ? 1 : dto.getStatus());
        sysRoleMapper.insert(role);
        log.info("新增角色 | id={} | code={} | 数据范围={}", role.getId(), role.getRoleCode(),
                DataScopeType.of(role.getDataScope()).getDesc());
        return role.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, RoleSaveDTO dto) {
        SysRole exist = requireRole(id);
        if (isBuiltIn(exist.getRoleCode()) && !exist.getRoleCode().equals(dto.getRoleCode())) {
            throw new BusinessException(ErrorCode.BUILT_IN_CANNOT_DELETE, "内置角色不允许修改角色编码");
        }
        Long sameCode = sysRoleMapper.selectCount(new QueryWrapper<SysRole>()
                .eq("role_code", dto.getRoleCode())
                .ne("id", id));
        if (sameCode != null && sameCode > 0) {
            throw new BusinessException(ErrorCode.DATA_ALREADY_EXIST, "角色编码已存在：" + dto.getRoleCode());
        }

        SysRole update = new SysRole();
        update.setId(id);
        update.setRoleCode(dto.getRoleCode());
        update.setRoleName(dto.getRoleName());
        update.setDescription(dto.getDescription());
        update.setDataScope(dto.getDataScope());
        update.setSort(dto.getSort());
        update.setStatus(dto.getStatus());
        sysRoleMapper.updateById(update);

        // 数据范围可能变了 → 该角色下所有用户的可见范围都要重算
        permissionCacheService.evictByRoleId(id);
        log.info("修改角色 | id={} | code={}", id, dto.getRoleCode());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysRole exist = requireRole(id);
        if (isBuiltIn(exist.getRoleCode())) {
            throw new BusinessException(ErrorCode.BUILT_IN_CANNOT_DELETE, "内置角色不可删除");
        }
        Long userCount = sysUserRoleMapper.countByRoleId(id);
        if (userCount != null && userCount > 0) {
            throw new BusinessException(ErrorCode.ROLE_CODE_IN_USE,
                    "该角色下还有 " + userCount + " 个用户，不可删除");
        }
        sysRolePermissionMapper.deleteByRoleId(id);
        // 同用户表：uk_role_code(role_code, deleted) 只能容纳一条已删除记录，
        // 因此逻辑删除时把编码改成墓碑名，避免"建-删-再建-再删"撞唯一键。
        String tombstone = tombstoneCode(exist.getRoleCode(), id);
        sysRoleMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SysRole>()
                .eq("id", id)
                .eq("deleted", 0)
                .set("deleted", 1)
                .set("role_code", tombstone));
        permissionCacheService.evictByRoleId(id);
        log.info("删除角色 | id={} | code={} → {}", id, exist.getRoleCode(), tombstone);
    }

    /** 墓碑角色编码（≤50 字符） */
    private String tombstoneCode(String roleCode, Long id) {
        String suffix = "_DEL_" + id;
        String base = roleCode == null ? "ROLE" : roleCode;
        int maxBase = 50 - suffix.length();
        if (base.length() > maxBase) {
            base = base.substring(0, Math.max(1, maxBase));
        }
        return base + suffix;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long id, Integer status) {
        SysRole exist = requireRole(id);
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "状态只能是 0（停用）或 1（启用）");
        }
        if (status == 0 && isBuiltIn(exist.getRoleCode())) {
            throw new BusinessException(ErrorCode.BUILT_IN_CANNOT_DELETE, "内置角色不可停用");
        }
        SysRole update = new SysRole();
        update.setId(id);
        update.setStatus(status);
        sysRoleMapper.updateById(update);
        // 停用角色会改变其下用户的权限集 → 必须失效
        permissionCacheService.evictByRoleId(id);
        log.info("修改角色状态 | id={} | status={}", id, status);
    }

    @Override
    public List<Long> getPermissionIds(Long roleId) {
        requireRole(roleId);
        return sysRolePermissionMapper.selectPermissionIdsByRoleId(roleId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String grantPermissions(Long roleId, List<Long> permissionIds) {
        SysRole role = requireRole(roleId);
        if (SessionConstant.ROLE_ADMIN.equals(role.getRoleCode())) {
            // 超管权限走"特权短路"，改它的授权清单没有意义，反而会让人误以为提权成功了
            throw new BusinessException(ErrorCode.CANNOT_GRANT_SUPER_ADMIN);
        }

        List<Long> target = permissionIds == null ? new ArrayList<>() : permissionIds;
        if (!target.isEmpty()) {
            List<SysPermission> perms = sysPermissionMapper.selectBatchIds(target);
            if (perms.size() != new LinkedHashSet<>(target).size()) {
                throw new BusinessException(ErrorCode.PERMISSION_NOT_FOUND, "存在不存在的权限ID");
            }
            for (SysPermission perm : perms) {
                if (perm.getStatus() == null || perm.getStatus() != 1) {
                    throw new BusinessException(ErrorCode.PARAM_ERROR,
                            "权限点已停用，不可授权：" + perm.getPermissionName());
                }
            }
        }

        // ---- 算差异（用于日志与接口返回，答辩时能讲清"这次改了什么"）----
        Set<Long> before = new HashSet<>(sysRolePermissionMapper.selectPermissionIdsByRoleId(roleId));
        Set<Long> after = new LinkedHashSet<>(target);
        long added = after.stream().filter(pid -> !before.contains(pid)).count();
        long removed = before.stream().filter(pid -> !after.contains(pid)).count();

        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        Long operatorId = current == null ? SessionConstant.SYSTEM_USER_ID : current.getUserId();

        sysRolePermissionMapper.deleteByRoleId(roleId);
        if (!after.isEmpty()) {
            sysRolePermissionMapper.insertBatch(roleId, new ArrayList<>(after), operatorId, LocalDateTime.now());
        }

        // ---- 关键一步：让这个角色下的所有用户立刻用上新权限 ----
        permissionCacheService.evictByRoleId(roleId);

        String summary = String.format("角色「%s」授权更新：新增 %d 个、移除 %d 个，当前共 %d 个",
                role.getRoleName(), added, removed, after.size());
        log.info("角色授权 | roleId={} | {} | 操作人={}", roleId, summary, operatorId);
        return summary;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeDataScope(Long roleId, Integer dataScope) {
        SysRole role = requireRole(roleId);
        if (dataScope == null || dataScope < 1 || dataScope > 5) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "数据范围取值为 1~5");
        }
        SysRole update = new SysRole();
        update.setId(roleId);
        update.setDataScope(dataScope);
        sysRoleMapper.updateById(update);
        permissionCacheService.evictByRoleId(roleId);
        log.info("修改角色数据范围 | roleId={} | {} → {}",
                roleId, DataScopeType.of(role.getDataScope()).getDesc(),
                DataScopeType.of(dataScope).getDesc());
    }

    @Override
    public List<UserVO> usersOfRole(Long roleId) {
        requireRole(roleId);
        List<Long> userIds = sysUserRoleMapper.selectUserIdsByRoleId(roleId);
        if (userIds.isEmpty()) {
            return new ArrayList<>();
        }
        List<SysUser> users = sysUserMapper.selectBatchIds(userIds);
        return users.stream().map(u -> {
            UserVO vo = new UserVO();
            vo.setId(u.getId());
            vo.setUsername(u.getUsername());
            vo.setNickname(u.getNickname());
            vo.setDeptId(u.getDeptId());
            vo.setStatus(u.getStatus());
            return vo;
        }).collect(Collectors.toList());
    }

    // ==================== 私有方法 ====================

    private SysRole requireRole(Long id) {
        SysRole role = id == null ? null : sysRoleMapper.selectById(id);
        if (role == null) {
            throw new BusinessException(ErrorCode.ROLE_NOT_FOUND);
        }
        return role;
    }

    /** 内置角色：超管。其余角色都允许管理员删改 */
    private boolean isBuiltIn(String roleCode) {
        return SessionConstant.ROLE_ADMIN.equals(roleCode);
    }

    private RoleVO toVO(SysRole role) {
        RoleVO vo = new RoleVO();
        vo.setId(role.getId());
        vo.setRoleCode(role.getRoleCode());
        vo.setRoleName(role.getRoleName());
        vo.setDescription(role.getDescription());
        vo.setDataScope(role.getDataScope());
        vo.setDataScopeDesc(DataScopeType.of(role.getDataScope()).getDesc());
        vo.setSort(role.getSort());
        vo.setStatus(role.getStatus());
        vo.setCreateTime(role.getCreateTime());
        return vo;
    }
}
