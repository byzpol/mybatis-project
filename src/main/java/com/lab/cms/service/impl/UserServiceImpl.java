package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lab.cms.annotation.DataScope;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.enums.DataScopeType;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.common.result.PageResult;
import com.lab.cms.config.CurrentUserArgumentResolver;
import com.lab.cms.dto.UserQueryDTO;
import com.lab.cms.dto.UserSaveDTO;
import com.lab.cms.dto.UserUpdateDTO;
import com.lab.cms.entity.SysDept;
import com.lab.cms.entity.SysRole;
import com.lab.cms.entity.SysUser;
import com.lab.cms.entity.SysUserRole;
import com.lab.cms.mapper.SysDeptMapper;
import com.lab.cms.mapper.SysRoleMapper;
import com.lab.cms.mapper.SysUserMapper;
import com.lab.cms.mapper.SysUserRoleMapper;
import com.lab.cms.service.OnlineUserRegistry;
import com.lab.cms.service.PasswordPolicyService;
import com.lab.cms.service.PermissionCacheService;
import com.lab.cms.service.UserService;
import com.lab.cms.support.DataScopeCondition;
import com.lab.cms.support.DataScopeContext;
import com.lab.cms.support.DataScopeHelper;
import com.lab.cms.util.CsvUtil;
import com.lab.cms.vo.UserRolePairVO;
import com.lab.cms.vo.UserVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 用户管理服务实现。
 *
 * <h3>本类体现的四条规矩</h3>
 * <ol>
 *   <li>查询走数据权限：{@code @DataScope} 解析出的部门集合在这里变成 SQL 条件，
 *       而不是"查完全表再内存过滤"（那样分页会错）。</li>
 *   <li>角色是"全量覆盖"：{@link #assignRoles} 先清理再批量插入，天然幂等。</li>
 *   <li>敏感操作立即失效鉴权缓存：改角色/改状态后，用户下一次请求就用新权限。</li>
 *   <li>禁止对自己下手：不能禁用/删除自己（否则可能把系统里最后一个管理员锁死）。</li>
 * </ol>
 */
@Service
public class UserServiceImpl implements UserService {

    private static final Logger log = LoggerFactory.getLogger(UserServiceImpl.class);

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private SysUserRoleMapper sysUserRoleMapper;

    @Autowired
    private SysRoleMapper sysRoleMapper;

    @Autowired
    private SysDeptMapper sysDeptMapper;

    @Autowired
    private PermissionCacheService permissionCacheService;

    /** 在线会话登记表（禁用/删除账号时踢人） */
    @Autowired
    private OnlineUserRegistry onlineUserRegistry;

    /** 口令强度策略（管理员重置密码也要过） */
    @Autowired
    private PasswordPolicyService passwordPolicyService;

    @Override
    @DataScope(deptColumn = "dept_id", userColumn = "create_by")
    public PageResult<UserVO> page(UserQueryDTO query) {
        query.normalize();
        query.checkSortFieldIn("id", "username", "create_time", "last_login_time");
        if (!query.hasSortField()) {
            // 缺省排序：XML 里不写 ORDER BY（避免与分页插件重复追加），统一在这里给默认值
            query.setSortField("id");
            query.setSortOrder("asc");
        }

        ScopeParam scope = resolveScope();
        log.debug("用户分页 | 数据范围={} | deptIds={} | selfOnly={}",
                DataScopeHelper.describe(), scope.deptIds, scope.selfOnly);

        IPage<UserVO> page = buildPage(query);
        IPage<UserVO> result = sysUserMapper.selectUserPage(page, query,
                scope.deptIds, scope.selfOnly, scope.currentUserId);

        // ---- 一次性补齐角色名（避免 N+1）----
        fillRoleNames(result.getRecords());
        return PageResult.of(result);
    }

    @Override
    @DataScope(deptColumn = "dept_id", userColumn = "create_by")
    public byte[] exportCsv(UserQueryDTO query) {
        if (query == null) {
            query = new UserQueryDTO();
        }
        // 导出与列表用同一套筛选 + 同一套数据权限：能看到的才导得出来
        ScopeParam scope = resolveScope();
        List<UserVO> rows = sysUserMapper.selectUserExport(query, scope.deptIds,
                scope.selfOnly, scope.currentUserId, SessionConstant.USER_EXPORT_MAX_ROWS);
        fillRoleNames(rows);

        List<String> headers = java.util.Arrays.asList(
                "用户ID", "用户名", "昵称", "部门", "角色", "手机号", "邮箱",
                "状态", "最后登录时间", "创建时间");
        List<List<String>> cells = new java.util.ArrayList<>();
        for (UserVO vo : rows) {
            cells.add(java.util.Arrays.asList(
                    str(vo.getId()),
                    vo.getUsername(),
                    vo.getNickname(),
                    vo.getDeptName(),
                    vo.getRoleNames(),
                    vo.getPhone(),
                    vo.getEmail(),
                    vo.getStatus() == null ? "" : (vo.getStatus() == 1 ? "正常" : "禁用"),
                    vo.getLastLoginTime() == null ? "" : vo.getLastLoginTime().toString(),
                    vo.getCreateTime() == null ? "" : vo.getCreateTime().toString()));
        }
        log.info("导出用户 CSV | 行数={} | 数据范围={} | 操作人={}",
                rows.size(), DataScopeHelper.describe(),
                CurrentUserArgumentResolver.getCurrentUser() == null ? "系统"
                        : CurrentUserArgumentResolver.getCurrentUser().getUsername());
        return CsvUtil.buildWithBom(headers, cells);
    }

    @Override
    @DataScope(deptColumn = "dept_id", userColumn = "create_by")
    public List<UserVO> listForExport(UserQueryDTO query, int limit) {
        if (query == null) {
            query = new UserQueryDTO();
        }
        ScopeParam scope = resolveScope();
        int safeLimit = limit <= 0 ? SessionConstant.USER_EXPORT_MAX_ROWS : limit;
        List<UserVO> rows = sysUserMapper.selectUserExport(query, scope.deptIds,
                scope.selfOnly, scope.currentUserId, safeLimit);
        fillRoleNames(rows);
        return rows;
    }

    /** 把 @DataScope 解析出的上下文翻译成 mapper 需要的参数 */
    private ScopeParam resolveScope() {
        LoginUser currentUser = CurrentUserArgumentResolver.getCurrentUser();
        ScopeParam scope = new ScopeParam();
        scope.currentUserId = currentUser == null ? null : currentUser.getUserId();

        DataScopeCondition cond = DataScopeContext.get();
        if (cond == null) {
            return scope;
        }
        DataScopeType mode = cond.getMode();
        if (mode == DataScopeType.SELF) {
            scope.selfOnly = true;
        } else if (mode != DataScopeType.ALL) {
            scope.deptIds = cond.getDeptIds();
            if (scope.deptIds == null || scope.deptIds.isEmpty()) {
                // 解析不到部门时退化成"仅本人"，绝不退化成"全部"
                scope.selfOnly = true;
            }
        }
        return scope;
    }

    private String str(Long value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 数据权限解析结果（deptIds 为空且 selfOnly=false 表示"全部数据"） */
    private static final class ScopeParam {
        private List<Long> deptIds;
        private boolean selfOnly;
        private Long currentUserId;
    }

    @Override
    public UserVO detail(Long id) {
        SysUser user = requireUser(id);
        UserVO vo = toVO(user);
        vo.setDeptName(resolveDeptName(user.getDeptId()));
        vo.setRoleIds(sysUserRoleMapper.selectRoleIdsByUserId(id));
        vo.setRoleNames(joinRoleNames(vo.getRoleIds()));
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(UserSaveDTO dto) {
        if (sysUserMapper.selectByUsername(dto.getUsername()) != null) {
            throw new BusinessException(ErrorCode.USERNAME_ALREADY_EXIST);
        }
        if (dto.getDeptId() != null && sysDeptMapper.selectById(dto.getDeptId()) == null) {
            throw new BusinessException(ErrorCode.DEPT_NOT_FOUND);
        }
        // ⚠️ 管理端新增账号也要过口令强度策略。
        //    这一条是压测脚本抓出来的漏网：注册/改密/重置都校验了，
        //    唯独"管理员建号"这条路放行了 12345678 —— 于是策略可以整体被绕过。
        passwordPolicyService.validate(dto.getPassword(), dto.getUsername());

        SysUser user = new SysUser();
        user.setUsername(dto.getUsername());
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setNickname(dto.getNickname());
        user.setPhone(emptyToNull(dto.getPhone()));
        user.setEmail(emptyToNull(dto.getEmail()));
        user.setDeptId(dto.getDeptId());
        user.setStatus(dto.getStatus() == null ? 1 : dto.getStatus());
        sysUserMapper.insert(user);

        if (dto.getRoleIds() != null && !dto.getRoleIds().isEmpty()) {
            doAssignRoles(user.getId(), dto.getRoleIds());
        }
        log.info("新增用户 | id={} | username={} | 角色数={}", user.getId(), user.getUsername(),
                dto.getRoleIds() == null ? 0 : dto.getRoleIds().size());
        return user.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(Long id, UserUpdateDTO dto) {
        SysUser exist = requireUser(id);
        if (dto.getDeptId() != null && sysDeptMapper.selectById(dto.getDeptId()) == null) {
            throw new BusinessException(ErrorCode.DEPT_NOT_FOUND);
        }
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        if (dto.getStatus() != null && dto.getStatus() == 0
                && current != null && current.getUserId().equals(id)) {
            throw new BusinessException(ErrorCode.CANNOT_OPERATE_SELF, "不能禁用自己的账号");
        }

        SysUser update = new SysUser();
        update.setId(exist.getId());
        update.setNickname(dto.getNickname());
        update.setPhone(emptyToNull(dto.getPhone()));
        update.setEmail(emptyToNull(dto.getEmail()));
        update.setDeptId(dto.getDeptId());
        update.setStatus(dto.getStatus());
        sysUserMapper.updateById(update);

        // roleIds 为 null 表示"不改角色"，空数组表示"清空角色"
        if (dto.getRoleIds() != null) {
            doAssignRoles(id, dto.getRoleIds());
        }
        permissionCacheService.evict(id);
        log.info("修改用户 | id={} | username={}", id, exist.getUsername());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysUser user = requireUser(id);
        checkNotSelf(id, "不能删除自己的账号");
        if (hasRole(id, SessionConstant.ROLE_ADMIN)) {
            throw new BusinessException(ErrorCode.BUILT_IN_CANNOT_DELETE, "不能删除超级管理员账号");
        }
        // ⚠️ 逻辑删除时把用户名改成"墓碑名"。
        //    原因：唯一索引是 uk_username(username, deleted)，一个用户名最多只能有一条已删除记录。
        //    "建 → 删 → 再建同名 → 再删" 时，第二条 deleted=1 会撞唯一键，
        //    表现为"第二次删除失败"，而且报的是数据库 1062，用户完全看不懂。
        //    这个缺陷是压测脚本连续跑两轮时抓出来的（第二轮删除全部失败、账号残留）。
        //    墓碑名的形式：原名 + "_del_" + id，超长时截断，保证 ≤50（列宽）。
        String tombstone = tombstoneName(user.getUsername(), id);
        sysUserMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SysUser>()
                .eq("id", id)
                .eq("deleted", 0)
                .set("deleted", 1)
                .set("username", tombstone));
        sysUserRoleMapper.deleteByUserId(id);
        permissionCacheService.evict(id);
        // 账号已删除：把该用户所有在线会话踢掉，避免"删了还能继续操作"
        int kicked = onlineUserRegistry.kickByUserId(id);
        log.info("删除用户（逻辑删除） | id={} | username={} → {} | 踢下线会话 {} 个",
                id, user.getUsername(), tombstone, kicked);
    }

    /** 生成不撞唯一键的墓碑用户名（≤50 字符） */
    private String tombstoneName(String username, Long id) {
        String suffix = "_del_" + id;
        String base = username == null ? "user" : username;
        int maxBase = 50 - suffix.length();
        if (base.length() > maxBase) {
            base = base.substring(0, Math.max(1, maxBase));
        }
        return base + suffix;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchDelete(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请至少选择一条记录");
        }
        int count = 0;
        for (Long id : ids) {
            // 逐个走 delete 的校验，避免批量接口绕过"不能删自己/不能删超管"
            delete(id);
            count++;
        }
        return count;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long id, Integer status) {
        requireUser(id);
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "状态只能是 0（禁用）或 1（正常）");
        }
        if (status == 0) {
            checkNotSelf(id, "不能禁用自己的账号");
        }
        SysUser update = new SysUser();
        update.setId(id);
        update.setStatus(status);
        sysUserMapper.updateById(update);
        // 禁用后必须立刻失效缓存：否则该用户凭旧 Session 仍能调通接口
        permissionCacheService.evict(id);
        int kicked = 0;
        if (status == 0) {
            // 再补一刀：把在线会话全部踢掉。
            // 只清缓存不够 —— 缓存只影响"权限是否够"，而"账号是否被禁用"要等下次登录才校验。
            kicked = onlineUserRegistry.kickByUserId(id);
        }
        log.info("修改用户状态 | id={} | status={} | 踢下线会话 {} 个", id, status, kicked);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(Long id, String newPassword) {
        SysUser user = requireUser(id);
        // 管理员重置同样走口令强度策略（否则这里是绕过口令策略的后门）
        passwordPolicyService.validate(newPassword, user.getUsername());
        SysUser update = new SysUser();
        update.setId(id);
        update.setPassword(passwordEncoder.encode(newPassword));
        sysUserMapper.updateById(update);
        log.info("重置用户密码 | id={} | username={} | 操作人={}",
                id, user.getUsername(),
                CurrentUserArgumentResolver.getCurrentUser() == null ? "系统"
                        : CurrentUserArgumentResolver.getCurrentUser().getUsername());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void assignRoles(Long id, List<Long> roleIds) {
        requireUser(id);
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        if (current != null && current.getUserId().equals(id)) {
            throw new BusinessException(ErrorCode.CANNOT_GRANT_SELF, "不能修改自己的角色");
        }
        doAssignRoles(id, roleIds);
    }

    @Override
    public List<Long> getRoleIds(Long id) {
        requireUser(id);
        return sysUserRoleMapper.selectRoleIdsByUserId(id);
    }

    @Override
    public List<UserVO> options() {
        QueryWrapper<SysUser> wrapper = new QueryWrapper<SysUser>()
                .select("id", "username", "nickname", "dept_id")
                .eq("status", 1)
                .orderByAsc("id");
        return sysUserMapper.selectList(wrapper).stream().map(u -> {
            UserVO vo = new UserVO();
            vo.setId(u.getId());
            vo.setUsername(u.getUsername());
            vo.setNickname(u.getNickname());
            vo.setDeptId(u.getDeptId());
            return vo;
        }).collect(Collectors.toList());
    }

    // ==================== 私有方法 ====================

    /**
     * 真正执行"全量覆盖角色"。
     * <p>先物理删除旧关系再批量插入，在同一事务内，外部看到的结果要么全旧要么全新。
     */
    private void doAssignRoles(Long userId, List<Long> roleIds) {
        if (roleIds != null && !roleIds.isEmpty()) {
            // 校验：角色必须存在且启用，否则会出现"授了一个停用角色但看不见权限"的怪状态
            List<SysRole> roles = sysRoleMapper.selectBatchIds(roleIds);
            if (roles.size() != roleIds.size()) {
                throw new BusinessException(ErrorCode.ROLE_NOT_FOUND, "存在不存在的角色ID");
            }
            for (SysRole role : roles) {
                if (role.getStatus() == null || role.getStatus() != 1) {
                    throw new BusinessException(ErrorCode.ROLE_DISABLED, "角色已停用：" + role.getRoleName());
                }
            }
        }
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        Long operatorId = current == null ? SessionConstant.SYSTEM_USER_ID : current.getUserId();

        sysUserRoleMapper.deleteByUserId(userId);
        if (roleIds != null && !roleIds.isEmpty()) {
            sysUserRoleMapper.insertBatch(userId, roleIds, operatorId, LocalDateTime.now());
        }
        // 角色变了 → 该用户的权限集必须立刻重算
        permissionCacheService.evict(userId);
    }

    /**
     * 构造分页对象。
     *
     * <h3>⚠️ 为什么不用 {@code PageQuery.toMpPage()}，而是自己加带表别名的排序</h3>
     * <p>用户分页是 {@code sys_user LEFT JOIN sys_dept} 的联表查询。
     * 若排序项只写 {@code create_time}，MySQL 会报
     * "Column 'create_time' in order clause is ambiguous" —— 两张表都有这一列。
     * 因此这里把排序列限定成 {@code u.xxx}。
     *
     * <p>同时这也解释了为什么 XML 里不再写 {@code ORDER BY}：
     * MP 的分页插件会把排序项追加到 SQL 末尾，两处都写就变成
     * {@code ORDER BY ... ORDER BY ...}（语法错误）。
     */
    private Page<UserVO> buildPage(UserQueryDTO query) {
        Page<UserVO> page = new Page<>(query.getPage(), query.getSize());
        boolean asc = "asc".equalsIgnoreCase(query.getSortOrder());
        page.addOrder(asc ? OrderItem.asc("u." + query.getSortField())
                : OrderItem.desc("u." + query.getSortField()));
        return page;
    }

    private SysUser requireUser(Long id) {
        SysUser user = id == null ? null : sysUserMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        return user;
    }

    private void checkNotSelf(Long id, String message) {
        LoginUser current = CurrentUserArgumentResolver.getCurrentUser();
        if (current != null && current.getUserId().equals(id)) {
            throw new BusinessException(ErrorCode.CANNOT_OPERATE_SELF, message);
        }
    }

    /** 用户是否持有超级管理员角色（用列表判断，避免 GROUP_CONCAT 截断带来的误判） */
    private boolean hasRole(Long userId, String roleCode) {
        List<String> codes = sysUserMapper.selectRoleCodesByUserId(userId);
        return codes != null && codes.contains(roleCode);
    }

    private String resolveDeptName(Long deptId) {
        if (deptId == null) {
            return null;
        }
        SysDept dept = sysDeptMapper.selectById(deptId);
        return dept == null ? null : dept.getDeptName();
    }

    private String emptyToNull(String s) {
        return (s == null || s.trim().isEmpty()) ? null : s.trim();
    }

    private UserVO toVO(SysUser user) {
        UserVO vo = new UserVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setPhone(user.getPhone());
        vo.setEmail(user.getEmail());
        vo.setAvatar(user.getAvatar());
        vo.setDeptId(user.getDeptId());
        vo.setStatus(user.getStatus());
        vo.setLastLoginTime(user.getLastLoginTime());
        vo.setCreateTime(user.getCreateTime());
        return vo;
    }

    /** 一页用户只查一次角色名，回填到 VO */
    private void fillRoleNames(List<UserVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        List<Long> ids = records.stream().map(UserVO::getId).collect(Collectors.toList());
        List<UserRolePairVO> pairs = sysUserMapper.selectRoleNamesByUserIds(ids);
        Map<Long, String> nameMap = new HashMap<>();
        for (UserRolePairVO pair : pairs) {
            nameMap.put(pair.getUserId(), pair.getRoleNames());
        }
        for (UserVO vo : records) {
            vo.setRoleNames(nameMap.getOrDefault(vo.getId(), ""));
        }
    }

    private String joinRoleNames(List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return "";
        }
        List<SysRole> roles = sysRoleMapper.selectBatchIds(roleIds);
        List<String> names = new ArrayList<>();
        for (SysRole role : roles) {
            names.add(role.getRoleName());
        }
        Collections.sort(names);
        return String.join(",", names);
    }
}
