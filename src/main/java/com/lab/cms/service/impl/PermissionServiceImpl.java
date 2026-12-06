package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.lab.cms.common.enums.DataScopeType;
import com.lab.cms.common.enums.PermType;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.dto.ListQueryDTO;
import com.lab.cms.dto.PermissionSaveDTO;
import com.lab.cms.entity.SysPermission;
import com.lab.cms.entity.SysRole;
import com.lab.cms.entity.SysRolePermission;
import com.lab.cms.mapper.SysPermissionMapper;
import com.lab.cms.mapper.SysRoleMapper;
import com.lab.cms.mapper.SysRolePermissionMapper;
import com.lab.cms.service.PermissionService;
import com.lab.cms.util.TreeUtil;
import com.lab.cms.vo.PermissionMatrixVO;
import com.lab.cms.vo.PermissionVO;
import com.lab.cms.vo.RoleVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 权限点管理服务实现。
 *
 * <h3>权限点是"配置数据"，不是"用户数据"</h3>
 * <p>它由开发者在开发期定义（与代码里的 {@code @RequirePermission} 一一对应），
 * 运营期只允许管理员改名、调顺序、停用，<b>不建议随意删</b>：
 * 删掉一个仍被代码引用的权限码，会让对应接口变成"谁都进不去"（fail-safe 拦死）。
 * 因此删除接口保留，但做了两道前置校验（有子节点 / 被角色使用）。
 */
@Service
public class PermissionServiceImpl implements PermissionService {

    private static final Logger log = LoggerFactory.getLogger(PermissionServiceImpl.class);

    @Autowired
    private SysPermissionMapper sysPermissionMapper;

    @Autowired
    private SysRoleMapper sysRoleMapper;

    @Autowired
    private SysRolePermissionMapper sysRolePermissionMapper;

    @Override
    public List<PermissionVO> list(ListQueryDTO query) {
        QueryWrapper<SysPermission> wrapper = new QueryWrapper<>();
        if (query != null) {
            if (query.getKeyword() != null && !query.getKeyword().trim().isEmpty()) {
                String kw = query.getKeyword().trim();
                wrapper.and(w -> w.like("permission_name", kw).or().like("permission_code", kw));
            }
            if (query.getPermType() != null) {
                wrapper.eq("perm_type", query.getPermType());
            }
            if (query.getStatus() != null) {
                wrapper.eq("status", query.getStatus());
            }
        }
        wrapper.orderByAsc("parent_id", "sort", "id");
        return sysPermissionMapper.selectList(wrapper).stream().map(this::toVO).collect(Collectors.toList());
    }

    @Override
    public List<PermissionVO> tree(ListQueryDTO query) {
        return TreeUtil.buildPermissionTree(list(query));
    }

    @Override
    public List<PermissionVO> menuTree() {
        // 角色授权面板需要"全部权限点"的树（菜单 + 按钮 + 接口），
        // 否则勾不出按钮级权限。前端按 perm_type 决定哪些节点可勾选。
        return TreeUtil.buildPermissionTree(list(new ListQueryDTO()));
    }

    @Override
    public PermissionVO detail(Long id) {
        return toVO(requirePermission(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(PermissionSaveDTO dto) {
        Long same = sysPermissionMapper.selectCount(new QueryWrapper<SysPermission>()
                .eq("permission_code", dto.getPermissionCode()));
        if (same != null && same > 0) {
            throw new BusinessException(ErrorCode.DATA_ALREADY_EXIST,
                    "权限编码已存在：" + dto.getPermissionCode());
        }
        if (dto.getParentId() != null && dto.getParentId() != 0L) {
            requirePermission(dto.getParentId());
        }

        SysPermission perm = new SysPermission();
        perm.setPermissionCode(dto.getPermissionCode());
        perm.setPermissionName(dto.getPermissionName());
        perm.setPermType(dto.getPermType() == null ? PermType.API.getCode() : dto.getPermType());
        perm.setParentId(dto.getParentId() == null ? 0L : dto.getParentId());
        perm.setPath(dto.getPath());
        perm.setHttpMethod(dto.getHttpMethod());
        perm.setIcon(dto.getIcon());
        perm.setSort(dto.getSort() == null ? 0 : dto.getSort());
        perm.setStatus(dto.getStatus() == null ? 1 : dto.getStatus());
        sysPermissionMapper.insert(perm);
        log.info("新增权限点 | id={} | code={}", perm.getId(), perm.getPermissionCode());
        return perm.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, PermissionSaveDTO dto) {
        SysPermission exist = requirePermission(id);
        Long same = sysPermissionMapper.selectCount(new QueryWrapper<SysPermission>()
                .eq("permission_code", dto.getPermissionCode())
                .ne("id", id));
        if (same != null && same > 0) {
            throw new BusinessException(ErrorCode.DATA_ALREADY_EXIST,
                    "权限编码已存在：" + dto.getPermissionCode());
        }
        if (dto.getParentId() != null && dto.getParentId().equals(id)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "父级不能是自己");
        }

        SysPermission update = new SysPermission();
        update.setId(id);
        update.setPermissionCode(dto.getPermissionCode());
        update.setPermissionName(dto.getPermissionName());
        update.setPermType(dto.getPermType());
        update.setParentId(dto.getParentId());
        update.setPath(dto.getPath());
        update.setHttpMethod(dto.getHttpMethod());
        update.setIcon(dto.getIcon());
        update.setSort(dto.getSort());
        update.setStatus(dto.getStatus());
        sysPermissionMapper.updateById(update);
        log.info("修改权限点 | id={} | code={} → {}", id, exist.getPermissionCode(), dto.getPermissionCode());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysPermission exist = requirePermission(id);
        Long children = sysPermissionMapper.countByParentId(id);
        if (children != null && children > 0) {
            throw new BusinessException(ErrorCode.PERM_HAS_CHILDREN);
        }
        Long usedByRoles = sysRolePermissionMapper.countByPermissionId(id);
        if (usedByRoles != null && usedByRoles > 0) {
            throw new BusinessException(ErrorCode.DATA_ALREADY_EXIST,
                    "该权限已被 " + usedByRoles + " 个角色使用，请先在角色授权中移除");
        }
        // 同用户/角色表：uk_permission_code(permission_code, deleted) 只能容纳一条已删除记录，
        // 逻辑删除时改成墓碑编码，避免"建-删-再建-再删"撞唯一键。
        String tombstone = tombstoneCode(exist.getPermissionCode(), id);
        sysPermissionMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SysPermission>()
                .eq("id", id)
                .eq("deleted", 0)
                .set("deleted", 1)
                .set("permission_code", tombstone));
        log.info("删除权限点 | id={} | code={} → {}", id, exist.getPermissionCode(), tombstone);
    }

    /** 墓碑权限编码（≤100 字符） */
    private String tombstoneCode(String permissionCode, Long id) {
        String suffix = "_del_" + id;
        String base = permissionCode == null ? "perm" : permissionCode;
        int maxBase = 100 - suffix.length();
        if (base.length() > maxBase) {
            base = base.substring(0, Math.max(1, maxBase));
        }
        return base + suffix;
    }

    @Override
    public PermissionMatrixVO matrix() {
        List<SysRole> roles = sysRoleMapper.selectList(new QueryWrapper<SysRole>()
                .orderByAsc("sort"));
        List<RoleVO> roleVOs = new ArrayList<>();
        for (SysRole role : roles) {
            RoleVO vo = new RoleVO();
            vo.setId(role.getId());
            vo.setRoleCode(role.getRoleCode());
            vo.setRoleName(role.getRoleName());
            vo.setDataScope(role.getDataScope());
            vo.setDataScopeDesc(DataScopeType.of(role.getDataScope()).getDesc());
            vo.setStatus(role.getStatus());
            roleVOs.add(vo);
        }

        List<SysRolePermission> relations = sysRolePermissionMapper.selectAllRelations();
        Map<Long, List<Long>> rolePermissions = new LinkedHashMap<>();
        for (SysRolePermission relation : relations) {
            rolePermissions.computeIfAbsent(relation.getRoleId(), k -> new ArrayList<>())
                    .add(relation.getPermissionId());
        }

        PermissionMatrixVO matrix = new PermissionMatrixVO();
        matrix.setRoles(roleVOs);
        matrix.setPermissions(tree(new ListQueryDTO()));
        matrix.setRolePermissions(rolePermissions);
        return matrix;
    }

    // ==================== 私有方法 ====================

    private SysPermission requirePermission(Long id) {
        SysPermission perm = id == null ? null : sysPermissionMapper.selectById(id);
        if (perm == null) {
            throw new BusinessException(ErrorCode.PERMISSION_NOT_FOUND);
        }
        return perm;
    }

    private PermissionVO toVO(SysPermission perm) {
        PermissionVO vo = new PermissionVO();
        vo.setId(perm.getId());
        vo.setPermissionCode(perm.getPermissionCode());
        vo.setPermissionName(perm.getPermissionName());
        vo.setPermType(perm.getPermType());
        vo.setPermTypeDesc(PermType.of(perm.getPermType()).getDesc());
        vo.setParentId(perm.getParentId());
        vo.setPath(perm.getPath());
        vo.setHttpMethod(perm.getHttpMethod());
        vo.setIcon(perm.getIcon());
        vo.setSort(perm.getSort());
        vo.setStatus(perm.getStatus());
        return vo;
    }
}
