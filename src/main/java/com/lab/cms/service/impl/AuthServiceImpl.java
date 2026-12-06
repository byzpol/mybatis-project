package com.lab.cms.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.lab.cms.common.constant.LoginUser;
import com.lab.cms.common.constant.SessionConstant;
import com.lab.cms.common.enums.DataScopeType;
import com.lab.cms.common.exception.BusinessException;
import com.lab.cms.common.exception.ErrorCode;
import com.lab.cms.config.CurrentUserArgumentResolver;
import com.lab.cms.dto.LoginDTO;
import com.lab.cms.dto.PasswordChangeDTO;
import com.lab.cms.dto.RegisterDTO;
import com.lab.cms.entity.SysDept;
import com.lab.cms.entity.SysLoginLog;
import com.lab.cms.entity.SysRole;
import com.lab.cms.entity.SysUser;
import com.lab.cms.mapper.SysDeptMapper;
import com.lab.cms.mapper.SysPermissionMapper;
import com.lab.cms.mapper.SysRoleMapper;
import com.lab.cms.mapper.SysUserMapper;
import com.lab.cms.mapper.SysUserRoleMapper;
import com.lab.cms.service.AuthService;
import com.lab.cms.service.LoginLogService;
import com.lab.cms.service.LoginAttemptService;
import com.lab.cms.service.OnlineUserRegistry;
import com.lab.cms.service.OperLogService;
import com.lab.cms.service.PasswordPolicyService;
import com.lab.cms.service.PermissionCacheService;
import com.lab.cms.util.TreeUtil;
import com.lab.cms.vo.CurrentUserVO;
import com.lab.cms.vo.LoginVO;
import com.lab.cms.vo.PermissionVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 认证服务实现。
 *
 * <h3>四个安全要点</h3>
 * <ol>
 *   <li><b>用户不存在与密码错误返回同一个错误码</b>：否则攻击者可枚举用户名。</li>
 *   <li><b>登出用 {@code invalidate()} 而不是 {@code removeAttribute()}</b>：
 *       后者只清属性，JSESSIONID 仍然有效，属于会话固定攻击面。</li>
 *   <li><b>登录成功后先 invalidate 旧 Session 再建新的</b>：保证登录前后 JSESSIONID 不同。</li>
 *   <li><b>日志里绝不出现明文密码或密码哈希</b>：只记"用户名或密码错误"。</li>
 * </ol>
 *
 * <h3>权限为什么不进 Session</h3>
 * <p>Session 里只放"我是谁"（userId/username/nickname/deptId…），
 * 权限集合每次从 {@link PermissionCacheService} 取。
 * 这样"管理员回收权限→用户下次请求立刻被拦"，不需要等用户重新登录。
 * 详见该缓存服务的类注释。
 */
@Service
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

    /**
     * BCrypt 编码器。
     * <p>只用 spring-security-crypto 这一个包，不引整套 Spring Security。
     * BCryptPasswordEncoder 无状态、线程安全，直接 new 成字段即可。
     */
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private SysRoleMapper sysRoleMapper;

    @Autowired
    private SysPermissionMapper sysPermissionMapper;

    @Autowired
    private SysDeptMapper sysDeptMapper;

    @Autowired
    private SysUserRoleMapper sysUserRoleMapper;

    @Autowired
    private PermissionCacheService permissionCacheService;

    @Autowired
    private OperLogService operLogService;

    /** 登录日志（认证审计：成功/失败都落库） */
    @Autowired
    private LoginLogService loginLogService;

    /** 登录失败计数与锁定 */
    @Autowired
    private LoginAttemptService loginAttemptService;

    /** 口令强度校验 */
    @Autowired
    private PasswordPolicyService passwordPolicyService;

    /** 在线会话登记表 */
    @Autowired
    private OnlineUserRegistry onlineUserRegistry;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO login(LoginDTO dto, HttpServletRequest request) {
        String username = dto.getUsername();
        String clientIp = CurrentUserArgumentResolver.getClientIp();

        // ---- 0. 先判锁定（必须在校验密码之前）----
        // 若放在密码校验之后，锁定就只是"事后提示"，攻击者仍能试出正确口令。
        if (loginAttemptService.isLocked(username)) {
            long remain = loginAttemptService.remainLockSeconds(username);
            log.warn("登录被拒：账号处于锁定期 | username={} | 剩余 {} 秒 | ip={}", username, remain, clientIp);
            recordAuthLog("登录", null, username, "账号处于锁定期", clientIp, 2, "登录失败次数过多，账号已锁定");
            throw new BusinessException(ErrorCode.LOGIN_LOCKED,
                    String.format("登录失败次数过多，账号已锁定，请 %d 分钟后再试", (remain + 59) / 60));
        }

        // ---- 1. 查用户 ----
        SysUser user = sysUserMapper.selectByUsername(username);
        if (user == null) {
            int remain = loginAttemptService.recordFailure(username);
            log.warn("登录失败：用户不存在 | username={} | ip={} | 剩余可尝试={}", username, clientIp, remain);
            recordAuthLog("登录", null, username, "用户不存在", clientIp, 2, "用户不存在");
            throw new BusinessException(ErrorCode.PASSWORD_ERROR, failMessage(remain));
        }

        // ---- 2. 账号禁用 ----
        if (user.getStatus() == null || user.getStatus() != 1) {
            log.warn("登录失败：账号被禁用 | username={} | userId={}", username, user.getId());
            recordAuthLog("登录", user.getId(), username, "账号被禁用", clientIp, 2, "账号已被禁用");
            throw new BusinessException(ErrorCode.USER_DISABLED);
        }

        // ---- 3. 密码比对（BCrypt.matches(明文, 密文)，顺序不能反）----
        if (!passwordEncoder.matches(dto.getPassword(), user.getPassword())) {
            int remain = loginAttemptService.recordFailure(username);
            log.warn("登录失败：密码错误 | username={} | userId={} | 剩余可尝试={}", username, user.getId(), remain);
            recordAuthLog("登录", user.getId(), username, "密码错误", clientIp, 2, "用户名或密码错误");
            throw new BusinessException(ErrorCode.PASSWORD_ERROR, failMessage(remain));
        }

        // ---- 3.1 登录成功：失败计数清零（避免正常用户被历史失败累积锁死）----
        loginAttemptService.reset(username);

        // ---- 4. 装载角色/权限/数据范围（走缓存）----
        Set<String> roles = permissionCacheService.getRoles(user.getId());
        Set<String> permissions = permissionCacheService.getPermissions(user.getId());
        Integer dataScope = permissionCacheService.getDataScope(user.getId());
        boolean superAdmin = roles.contains(SessionConstant.ROLE_ADMIN);

        // ---- 5. 组装会话用户 ----
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(user.getId());
        loginUser.setUsername(user.getUsername());
        loginUser.setNickname(user.getNickname());
        loginUser.setAvatar(user.getAvatar());
        loginUser.setDeptId(user.getDeptId());
        loginUser.setDeptName(resolveDeptName(user.getDeptId()));
        loginUser.setRoles(roles);
        loginUser.setPermissions(permissions);
        loginUser.setSuperAdmin(superAdmin);
        loginUser.setDataScope(dataScope);

        // ---- 6. 换 Session（防会话固定）----
        HttpSession oldSession = request.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute(SessionConstant.LOGIN_USER, loginUser);
        session.setMaxInactiveInterval(SessionConstant.SESSION_TIMEOUT_SECONDS);

        // ---- 6.1 登记在线会话（供"在线用户"页与"强制下线"使用）----
        onlineUserRegistry.register(session, loginUser, clientIp, loginUser.getDeptName());

        // ---- 7. 只更新 last_login_time（不碰审计列，避免登录瞬间 update_time 为空）----
        sysUserMapper.update(null, new UpdateWrapper<SysUser>()
                .eq("id", user.getId())
                .set("last_login_time", LocalDateTime.now()));

        recordAuthLog("登录", user.getId(), user.getUsername(), "登录成功", clientIp, 1, null);
        log.info("登录成功 | username={} | userId={} | roles={} | 权限数={} | 数据范围={}",
                username, user.getId(), roles, permissions.size(), DataScopeType.of(dataScope).getDesc());

        return toLoginVO(user.getId(), user.getUsername(), user.getNickname(), user.getAvatar(),
                loginUser.getDeptId(), loginUser.getDeptName(), roles, permissions, superAdmin, dataScope);
    }

    @Override
    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return;
        }
        Object attr = session.getAttribute(SessionConstant.LOGIN_USER);
        if (attr instanceof LoginUser) {
            LoginUser user = (LoginUser) attr;
            log.info("登出 | username={} | userId={}", user.getUsername(), user.getUserId());
            // 退出时顺手清掉该用户的鉴权缓存：下次登录必然回源，避免"退出后旧权限残留"
            permissionCacheService.evict(user.getUserId());
            recordAuthLog("退出", user.getUserId(), user.getUsername(), "退出登录",
                    CurrentUserArgumentResolver.getClientIp(), 1, null);
        }
        // ⚠️ 先取 sessionId 再 invalidate：销毁后再取 id 属于未定义行为（Tomcat 可能抛 IllegalStateException）
        String sessionId = session.getId();
        session.invalidate();
        // 显式摘掉在线表记录：监听器是兜底，这里保证"退出即消失"，不依赖容器回调时序
        onlineUserRegistry.remove(sessionId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginVO register(RegisterDTO dto) {
        if (sysUserMapper.selectByUsername(dto.getUsername()) != null) {
            throw new BusinessException(ErrorCode.USERNAME_ALREADY_EXIST);
        }
        // 口令强度校验（长度/字母+数字/弱口令字典/不得含用户名/不得连续）
        passwordPolicyService.validate(dto.getPassword(), dto.getUsername());

        SysUser user = new SysUser();
        user.setUsername(dto.getUsername());
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setNickname(dto.getNickname());
        user.setPhone(emptyToNull(dto.getPhone()));
        user.setEmail(emptyToNull(dto.getEmail()));
        user.setStatus(1);
        sysUserMapper.insert(user);

        // 分配默认角色（ROLE_AUTHOR）。角色若被停用则不分配 —— 注册成功但不给权限，
        // 而不是"硬塞一个停用角色"导致后续登录算出奇怪的权限集。
        SysRole defaultRole = sysRoleMapper.selectOne(new QueryWrapper<SysRole>()
                .eq("role_code", SessionConstant.DEFAULT_ROLE_CODE)
                .eq("status", 1)
                .last("LIMIT 1"));
        if (defaultRole != null) {
            sysUserRoleMapper.insertBatch(user.getId(),
                    Collections.singletonList(defaultRole.getId()), user.getId(), LocalDateTime.now());
            log.info("注册成功并分配默认角色 | username={} | role={}",
                    user.getUsername(), defaultRole.getRoleCode());
        } else {
            log.warn("注册成功但默认角色不存在或已停用 | username={}", user.getUsername());
        }

        Set<String> roles = permissionCacheService.getRoles(user.getId());
        Set<String> permissions = permissionCacheService.getPermissions(user.getId());
        return toLoginVO(user.getId(), user.getUsername(), user.getNickname(), user.getAvatar(),
                user.getDeptId(), resolveDeptName(user.getDeptId()), roles, permissions,
                roles.contains(SessionConstant.ROLE_ADMIN), permissionCacheService.getDataScope(user.getId()));
    }

    @Override
    public CurrentUserVO currentUser(LoginUser user) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        CurrentUserVO vo = new CurrentUserVO();
        vo.setUserId(user.getUserId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setAvatar(user.getAvatar());
        vo.setDeptId(user.getDeptId());
        vo.setDeptName(resolveDeptName(user.getDeptId()));

        // 权限每次取缓存里的最新值（不回退到 Session 快照）
        Set<String> roles = permissionCacheService.getRoles(user.getUserId());
        Set<String> permissions = permissionCacheService.getPermissions(user.getUserId());
        Integer dataScope = permissionCacheService.getDataScope(user.getUserId());
        boolean superAdmin = roles.contains(SessionConstant.ROLE_ADMIN);

        vo.setRoles(roles);
        vo.setPermissions(permissions);
        vo.setSuperAdmin(superAdmin);
        vo.setDataScope(dataScope);
        vo.setDataScopeDesc(DataScopeType.of(dataScope).getDesc());

        // 菜单树：按当前用户实际拥有的菜单权限渲染
        List<PermissionVO> menuNodes = sysPermissionMapper.selectMenusByUserId(user.getUserId())
                .stream().map(p -> {
                    PermissionVO node = new PermissionVO();
                    node.setId(p.getId());
                    node.setPermissionCode(p.getPermissionCode());
                    node.setPermissionName(p.getPermissionName());
                    node.setPermType(p.getPermType());
                    node.setParentId(p.getParentId());
                    node.setPath(p.getPath());
                    node.setIcon(p.getIcon());
                    node.setSort(p.getSort());
                    node.setStatus(p.getStatus());
                    return node;
                }).collect(Collectors.toList());
        vo.setMenus(TreeUtil.buildPermissionTree(menuNodes));
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changePassword(LoginUser user, PasswordChangeDTO dto) {
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        SysUser dbUser = sysUserMapper.selectById(user.getUserId());
        if (dbUser == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        if (!passwordEncoder.matches(dto.getOldPassword(), dbUser.getPassword())) {
            throw new BusinessException(ErrorCode.PASSWORD_ERROR, "原密码不正确");
        }
        if (passwordEncoder.matches(dto.getNewPassword(), dbUser.getPassword())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "新密码不能与原密码相同");
        }
        // 口令强度校验（改密同样要拦弱口令，否则"注册严格、改密随意"等于没做）
        passwordPolicyService.validate(dto.getNewPassword(), user.getUsername());
        SysUser update = new SysUser();
        update.setId(user.getUserId());
        update.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        sysUserMapper.updateById(update);
        log.info("用户自助修改密码 | userId={} | username={}", user.getUserId(), user.getUsername());
    }

    @Override
    public boolean isUsernameAvailable(String username) {
        if (username == null || username.trim().isEmpty()) {
            return false;
        }
        return sysUserMapper.selectByUsername(username.trim()) == null;
    }

    // ==================== 私有方法 ====================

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

    /**
     * 写一条认证类操作日志（登录/退出）。
     *
     * <p>认证接口没有加 {@code @OperLog}（登录时还没登录态，切面取不到操作人），
     * 因此在 Service 里显式落一条，保证"谁在什么时候从哪个 IP 登录过"可查。
     */
    /**
     * 登录失败提示语。
     *
     * <p>失败次数提示对<b>已存在</b>与<b>不存在</b>的用户完全一致 ——
     * 否则"剩余可尝试 3 次"与"剩余可尝试 5 次"的差别又能用来枚举账号。
     *
     * @param remain 剩余可尝试次数；0 表示本次失败已触发锁定
     */
    private String failMessage(int remain) {
        if (remain <= 0) {
            return String.format("用户名或密码错误，失败次数已达上限，账号锁定 %d 分钟",
                    SessionConstant.LOGIN_LOCK_MINUTES);
        }
        return String.format("用户名或密码错误，还可尝试 %d 次", remain);
    }

    /**
     * 写一条认证日志（登录成功 / 失败 / 锁定 / 退出）。
     *
     * <p>落到 {@code sys_login_log} 而不是 {@code sys_oper_log}：认证事件没有"操作人上下文"，
     * 且需要按"结果 / 时间 / 用户名"独立筛选（见 {@code SysLoginLog} 类注释）。
     *
     * @param userId 用户ID（用户名不存在时传 null；这类记录正是撞库的线索）
     * @param status 0=失败 1=成功
     */
    private void recordAuthLog(String scene, Long userId, String username, String desc,
                               String ip, int status, String errorMsg) {
        String message = scene + "：" + desc + (errorMsg == null ? "" : "（" + errorMsg + "）");
        loginLogService.record(username, userId, ip, currentUserAgent(), status, message);
    }

    /** 当前请求的 User-Agent（写登录日志用；取不到返回 null） */
    private String currentUserAgent() {
        try {
            org.springframework.web.context.request.ServletRequestAttributes attributes =
                    (org.springframework.web.context.request.ServletRequestAttributes)
                            org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            return attributes == null ? null : attributes.getRequest().getHeader("User-Agent");
        } catch (Exception e) {
            return null;
        }
    }

    private LoginVO toLoginVO(Long userId, String username, String nickname, String avatar,
                              Long deptId, String deptName, Set<String> roles, Set<String> permissions,
                              boolean superAdmin, Integer dataScope) {
        LoginVO vo = new LoginVO();
        vo.setUserId(userId);
        vo.setUsername(username);
        vo.setNickname(nickname);
        vo.setAvatar(avatar);
        vo.setDeptId(deptId);
        vo.setDeptName(deptName);
        vo.setRoles(roles);
        vo.setPermissions(permissions);
        vo.setSuperAdmin(superAdmin);
        vo.setDataScope(dataScope);
        vo.setDataScopeDesc(DataScopeType.of(dataScope).getDesc());
        vo.setLoginTime(LocalDateTime.now());
        return vo;
    }
}
