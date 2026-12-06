package com.lab.cms.service;

import com.lab.cms.common.enums.DataScopeType;
import com.lab.cms.mapper.SysRoleMapper;
import com.lab.cms.mapper.SysUserMapper;
import com.lab.cms.mapper.SysUserRoleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 鉴权缓存服务：把"用户 → 角色码/权限码/数据范围"放进进程内缓存。
 *
 * <h3>为什么需要它（这是本域的核心设计决定之一）</h3>
 * <p>团队主工程的做法是"登录时把权限集合放进 Session"，代码里也写明了代价：
 * <b>管理员在线给用户加权限后，该用户必须重新登录才生效</b>。
 * 而任务书 C-07 的要求恰恰是"权限变更后鉴权缓存刷新" —— 也就是说，
 * 回收权限必须立刻生效，否则"回收"等于没做。
 *
 * <p>本类的解法是：
 * <ul>
 *   <li>权限集合<b>不进 Session</b>，只缓存 userId → 权限集合；</li>
 *   <li>授权 / 回收 / 角色变更后，按 userId 或按 roleId 精确失效；</li>
 *   <li>TTL（默认 300s）只作为兜底：万一某条失效路径被漏掉，最多 5 分钟自愈。</li>
 * </ul>
 *
 * <h3>⚠️ 已知限制（答辩时如实说，不要掩盖）</h3>
 * <ul>
 *   <li>缓存在<b>单机内存</b>里。多实例部署时 A 实例失效不到 B 实例的缓存，
 *       需要换 Redis（{@code DEL user:perm:{id}} + 发布订阅/短 TTL）。</li>
 *   <li>应用运行期间如果直接改数据库，缓存不会感知 —— 请调用
 *       {@code DELETE /api/v1/system/cache/permissions} 手动清空，或重启。</li>
 * </ul>
 */
@Service
public class PermissionCacheService {

    private static final Logger log = LoggerFactory.getLogger(PermissionCacheService.class);

    /** userId → 缓存条目 */
    private final ConcurrentHashMap<Long, CachedPermissions> cache = new ConcurrentHashMap<>();

    /** 命中/未命中计数（{@code GET /api/v1/system/cache/permissions} 展示，答辩时能讲清缓存效果） */
    private final AtomicLong hitCount = new AtomicLong();
    private final AtomicLong missCount = new AtomicLong();
    private final AtomicLong evictCount = new AtomicLong();

    /** 缓存 TTL（秒），可通过 db.properties 的 auth.permission-cache-ttl-seconds 调整 */
    @Value("${auth.permission-cache-ttl-seconds:300}")
    private long ttlSeconds;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private SysRoleMapper sysRoleMapper;

    @Autowired
    private SysUserRoleMapper sysUserRoleMapper;

    /**
     * 取用户的权限码集合（走缓存）。
     */
    public Set<String> getPermissions(Long userId) {
        return getEntry(userId).permissions;
    }

    /** 取用户的角色码集合（走缓存） */
    public Set<String> getRoles(Long userId) {
        return getEntry(userId).roles;
    }

    /**
     * 取用户生效的数据范围（走缓存）。
     * <p>无角色时返回 {@link DataScopeType#SELF} 的码值（最严格），不会退化成"全部"。
     */
    public Integer getDataScope(Long userId) {
        Integer scope = getEntry(userId).dataScope;
        return scope == null ? DataScopeType.SELF.getCode() : scope;
    }

    /**
     * 判断用户是否拥有全部所需权限（AND）。
     *
     * @param superAdmin 是否超管：超管直接放行（特权短路只在这一处）
     */
    public boolean hasAllPermissions(Long userId, boolean superAdmin, String... codes) {
        if (superAdmin) {
            return true;
        }
        if (userId == null || codes == null || codes.length == 0) {
            return false;
        }
        Set<String> owned = getPermissions(userId);
        for (String code : codes) {
            if (!owned.contains(code)) {
                return false;
            }
        }
        return true;
    }

    /** 判断用户是否拥有任一所需权限（OR） */
    public boolean hasAnyPermission(Long userId, boolean superAdmin, String... codes) {
        if (superAdmin) {
            return true;
        }
        if (userId == null || codes == null || codes.length == 0) {
            return false;
        }
        Set<String> owned = getPermissions(userId);
        for (String code : codes) {
            if (owned.contains(code)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 让某个用户的缓存失效（用户角色变了、账号被禁用时调用）。
     */
    public void evict(Long userId) {
        if (userId == null) {
            return;
        }
        if (cache.remove(userId) != null) {
            evictCount.incrementAndGet();
            log.debug("鉴权缓存失效：userId={}", userId);
        }
    }

    /**
     * 让某个角色下的所有用户缓存失效（角色授权/回收后调用）。
     *
     * <p>这是"权限变更即时生效"的关键一步：改的是角色，受影响的是这个角色下的每一个人。
     */
    public void evictByRoleId(Long roleId) {
        if (roleId == null) {
            return;
        }
        List<Long> userIds = sysUserRoleMapper.selectUserIdsByRoleId(roleId);
        for (Long userId : userIds) {
            evict(userId);
        }
        log.info("鉴权缓存按角色失效：roleId={}，受影响用户数={}", roleId, userIds.size());
    }

    /** 清空全部缓存（供运维接口与演示用） */
    public int evictAll() {
        int size = cache.size();
        cache.clear();
        log.info("鉴权缓存已整体清空，清掉 {} 条", size);
        return size;
    }

    /**
     * 缓存运行状态（运维接口返回，答辩时可用来讲缓存命中率）。
     */
    public Map<String, Object> stats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        long hit = hitCount.get();
        long miss = missCount.get();
        long total = hit + miss;
        stats.put("size", cache.size());
        stats.put("hitCount", hit);
        stats.put("missCount", miss);
        stats.put("hitRate", total == 0 ? 0.0 : Math.round(hit * 10000.0 / total) / 100.0);
        stats.put("evictCount", evictCount.get());
        stats.put("ttlSeconds", ttlSeconds);
        stats.put("cachedUserIds", cache.keySet());
        return stats;
    }

    // ==================== 内部 ====================

    /** 取缓存条目，未命中或已过期则回源数据库 */
    private CachedPermissions getEntry(Long userId) {
        if (userId == null) {
            return CachedPermissions.EMPTY;
        }
        CachedPermissions entry = cache.get(userId);
        long now = System.currentTimeMillis();
        if (entry != null && entry.expireAt > now) {
            hitCount.incrementAndGet();
            return entry;
        }
        missCount.incrementAndGet();
        CachedPermissions loaded = loadFromDb(userId);
        loaded.expireAt = now + ttlSeconds * 1000L;
        cache.put(userId, loaded);
        return loaded;
    }

    /**
     * 从数据库装载：两条"多行"查询 + 一条范围查询，在 Java 侧聚合成集合。
     *
     * <p>⚠️ 不用 SQL 的 {@code GROUP_CONCAT}：它的 {@code group_concat_max_len} 默认 1024 字节，
     * 超过会被静默截断。本工程实测踩到过：admin 有 66 个权限码，拼出来正好 1024，
     * 结果只剩 63 个 —— 表现为"某些接口莫名 403"，且没有任何报错。
     */
    private CachedPermissions loadFromDb(Long userId) {
        Set<String> roles = new LinkedHashSet<>(nullSafe(sysUserMapper.selectRoleCodesByUserId(userId)));
        Set<String> permissions = new LinkedHashSet<>(nullSafe(sysUserMapper.selectPermissionCodesByUserId(userId)));
        Integer dataScope = sysRoleMapper.selectMinDataScopeByUserId(userId);
        log.debug("鉴权缓存回源：userId={}，角色数={}，权限数={}，数据范围={}",
                userId, roles.size(), permissions.size(), dataScope);
        return new CachedPermissions(roles, permissions, dataScope);
    }

    private List<String> nullSafe(List<String> list) {
        return list == null ? Collections.emptyList() : list;
    }

    /**
     * 缓存条目（不可变，除了 expireAt）。
     */
    private static final class CachedPermissions {

        static final CachedPermissions EMPTY =
                new CachedPermissions(Collections.emptySet(), Collections.emptySet(),
                        DataScopeType.SELF.getCode());

        final Set<String> roles;
        final Set<String> permissions;
        final Integer dataScope;
        volatile long expireAt;

        CachedPermissions(Set<String> roles, Set<String> permissions, Integer dataScope) {
            this.roles = Collections.unmodifiableSet(roles);
            this.permissions = Collections.unmodifiableSet(permissions);
            this.dataScope = dataScope;
        }
    }
}
