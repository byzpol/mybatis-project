package com.lab.cms.controller;

import com.lab.cms.annotation.OperLog;
import com.lab.cms.annotation.RequirePermission;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringJUnit4ClassRunner;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import javax.sql.DataSource;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * S12「审核鉴权与防越权拦截」的<b>静态核查</b>：把"权限注解有没有漏"变成可重复判据。
 *
 * <h2>为什么这条要写成测试，而不是在报告里人工数一遍</h2>
 * <p>手册 S12 的核查项是"权限注解覆盖全部接口，没有一个写接口漏掉"。
 * 人工数一遍能得到当时的结果，但<b>下一次加接口时没人会再数</b>——
 * 而"新加了个写接口、忘了加 {@code @RequirePermission}"正是最典型的越权成因：
 * 编译通过、功能正常、只有安全检查缺失，测试不红就永远发现不了。
 *
 * <p>所以这里用<b>反射遍历</b>控制器，把规则写成断言：
 * <ol>
 *   <li>文章模块的<b>每一个</b>接口都必须有 {@code @RequirePermission}；</li>
 *   <li>注解里的权限码必须<b>真实存在于 {@code sys_permission} 表</b>
 *       （拼错不会报错，只会在运行时变成"谁都没权限"或"谁都有权限"）；</li>
 *   <li><b>写接口必须有 {@code @OperLog}、读接口必须没有</b>
 *       （查询不记操作日志是 S11 定下的口径）；</li>
 *   <li>本项目其余控制器里"没有权限注解"的方法，必须正好等于一份<b>写死的豁免清单</b>
 *       —— 将来有人新加一个没有权限注解的接口，这条会立刻红，逼他
 *       要么加上注解、要么显式把方法名加进豁免清单并说明理由。</li>
 * </ol>
 *
 * <h2>⚠️ 豁免清单为什么写在测试里而不是注解里</h2>
 * <p>豁免的三种"正当理由"是：<b>探针</b>（健康检查要被监控系统匿名调用）、
 * <b>认证入口</b>（登录时还没有身份，无从鉴权）、<b>主干自测</b>（S05/S06 留的验证接口，
 * 只依赖"必须登录"，将来要删）。这三种理由互相不同，没法用注解表达；
 * 而写在测试里，<b>加一行就要改一次测试</b>，改动本身会出现在 code review 里。
 */
@RunWith(SpringJUnit4ClassRunner.class)
@ContextConfiguration(classes = com.lab.cms.config.SpringConfig.class)
public class ApiPermissionCoverageTest {

    /** 文章模块控制器：这里的接口<b>不允许</b>任何豁免。 */
    private static final Class<?> ARTICLE_CONTROLLER = ArticleController.class;

    /** 文章域权限码前缀。 */
    private static final String ARTICLE_DOMAIN = "article:";

    /**
     * 全项目所有 Controller。
     *
     * <p>⚠️ <b>S24 把这里从"写死的 4 个"改成了一个常量数组</b>，原因很实在：
     * 原来两个测试里各写了一遍 {@code {ArticleController, AuthController,
     * HealthController, SystemController}}，于是新增的
     * {@code CategoryController / TagController / LogController / ReportController}
     * <b>完全不在护栏覆盖范围内</b> —— 它们漏加 {@code @RequirePermission} 时测试照样绿。
     *
     * <p>这正是"护栏本身需要被护栏"的典型：一条用来防止新接口漏加权限注解的断言，
     * 因为维护者（我）忘了把它新加的类登记进来，而对新代码静默失效。
     * 合并成一个常量后，以后加控制器只需改这一处。
     */
    private static final Class<?>[] ALL_CONTROLLERS = {
            ArticleController.class,
            AuthController.class,
            HealthController.class,
            SystemController.class,
            // ↓ S24 新增的四个域
            CategoryController.class,
            TagController.class,
            LogController.class,
            ReportController.class,
            // ↓ 成员C 权限域合并后新增的六个控制器（合并时漏登记 = 护栏对新代码失效）
            UserController.class,
            RoleController.class,
            PermissionController.class,
            DeptController.class,
            ApplyController.class,
            ExportTaskController.class
    };

    /**
     * 各业务域控制器 → 期望的权限码前缀。
     *
     * <p>⚠️ 这张表是"权限边界"的可执行表达：{@code CategoryController} 里的端点
     * 只能要 {@code category:*} 的权限，不能出现 {@code article:*} 或 {@code log:*}。
     * 一旦有人图省事把 {@code @RequirePermission("article:view")} 抄到分类接口上，
     * 这里会立刻红 —— 否则那种错误在运行期的表现是"权限校验通过了但校验的是错的权限"，
     * 多数情况下没人会发现。
     *
     * <p>⚠️ {@code SystemController} 与 {@code AuthController} 不在这张表里：
     * 它们的端点全部在 {@link #EXEMPT_METHODS} 豁免清单中（探针 / 认证入口 / 主干自测），
     * 本就不要求权限码，用"前缀匹配"去校验它们没有意义。
     */
    private static final java.util.Map<Class<?>, String> DOMAIN_PREFIX = new java.util.LinkedHashMap<>();

    static {
        DOMAIN_PREFIX.put(ArticleController.class, ARTICLE_DOMAIN);
        DOMAIN_PREFIX.put(CategoryController.class, "category:");
        DOMAIN_PREFIX.put(TagController.class, "category:");
        DOMAIN_PREFIX.put(LogController.class, "log:");
        DOMAIN_PREFIX.put(ReportController.class, "report:");
        // ↓ 成员C 权限域统一用 system: 前缀
        //   （system:user:* / system:role:* / system:perm:* / system:dept:* /
        //     system:apply:* / system:export:*）
        DOMAIN_PREFIX.put(UserController.class, "system:");
        DOMAIN_PREFIX.put(RoleController.class, "system:");
        DOMAIN_PREFIX.put(PermissionController.class, "system:");
        DOMAIN_PREFIX.put(DeptController.class, "system:");
        DOMAIN_PREFIX.put(ApplyController.class, "system:");
        DOMAIN_PREFIX.put(ExportTaskController.class, "system:");
    }

    /** 全项目"刻意不加 {@code @RequirePermission} 的接口"清单。
     *
     * <p>格式 {@code 控制器简单类名#方法名}。每一条都写明为什么可以不加。
     * <p>⚠️ 这个清单<b>只允许因为上面三类理由增长</b>；业务接口一律不许进来。
     */
    private static final Set<String> EXEMPT_METHODS = new LinkedHashSet<>(Arrays.asList(
            // —— 认证入口：登录时还没有身份，无从鉴权；登出与 /me 只要求"已登录"，
            //    由 LoginInterceptor 负责，不需要功能权限。
            "AuthController#login",
            "AuthController#logout",
            "AuthController#me",
            // —— 成员C 权限域合并后新增的认证自助入口（同样只要求"已登录"或干脆公开）：
            //    register / checkUsername 属于未登录态的注册流程；
            //    current 与 me 等价（保留两条路径是为了兼容两边的前端）；
            //    changePassword 是自助改密，只能改自己的口令，不需要功能权限。
            "AuthController#register",
            "AuthController#checkUsername",
            "AuthController#current",
            "AuthController#changePassword",
            // —— 探针：健康检查与回环验证要被监控/部署脚本匿名调用。
            //    ⚠️ HealthController 里带了 S06 的自测端点（page-echo / require-param /
            //    boom / db-roundtrip），它们同样是"验证基座行为"的探针，不承载业务数据。
            "HealthController#ping",
            "HealthController#pageEcho",
            "HealthController#requireParam",
            "HealthController#boom",
            "HealthController#dbRoundtrip",
            // —— 主干自测：S05/S06 留给主干验证用的，只要求登录，不要求功能权限。
            //    如将来删除这些自测接口，本清单同步删。
            "SystemController#health",
            // 字典接口只返回枚举字典（状态、类型这些标签），任何登录用户渲染页面都要用，
            // 不承载业务数据，因此不设功能权限。
            "SystemController#dicts",
            "SystemController#selfTestOperLog",
            "SystemController#selfTestException",
            // —— 下拉数据（合并成员C 权限域时补）：只返回 id + 名称，供筛选框与选择器使用，
            //    不含任何敏感字段；任何登录用户都可能用到，不设功能权限。
            "RoleController#all",
            "UserController#options"
            // ⚠️ S24 新增的四个域一个都没进这个清单 —— 它们的每个端点都有权限码。
            //    这正是本清单与 ALL_CONTROLLERS 必须同步维护的意义：
            //    如果有人给新域加了端点又忘了加权限注解，它会出现在"实际无注解集合"里
            //    而不在本清单里，testUnannotatedEndpointsEqualToExemptionList 立刻失败。
    ));

    /**
     * 「本人资源」型接口：不挂固定功能权限码，越权由 Service 里的归属校验挡住
     * —— 用户看到的、能下载的、能删的只有自己的东西，超管才看全部。
     *
     * <p>与 {@link #EXEMPT_METHODS} 的区别：那一组是"根本不需要身份或只要求已登录"，
     * 这一组<b>是业务接口</b>（写完数据要记 @OperLog），只是不适合用固定权限码表达
     * "只能碰自己的"这个语义。把它们塞进固定权限码体系里反而会出错：
     * 一旦给"导出任务列表"挂上 {@code system:export:manage}，
     * 普通用户连自己的导出进度都查不了。
     */
    private static final Set<String> SELF_SERVICE_METHODS = new LinkedHashSet<>(Arrays.asList(
            // —— 我的申请：任何人都要能看自己提交过的工单
            "ApplyController#myApplies",
            // —— 导出任务：提交 / 列表 / 详情 / 下载 / 删除全是"自己的任务"，
            //    真正的权限差异（能不能导出用户数据）由 Service 按 taskType 逐个校验
            "ExportTaskController#submit",
            "ExportTaskController#page",
            "ExportTaskController#detail",
            "ExportTaskController#download",
            "ExportTaskController#delete"
    ));

    /** 豁免清单 + 本人资源清单的并集：这两组都不要求固定权限注解。 */
    private static Set<String> allPermissionFreeMethods() {
        Set<String> all = new LinkedHashSet<>(EXEMPT_METHODS);
        all.addAll(SELF_SERVICE_METHODS);
        return all;
    }

    /** 需要 Spring 上下文里的数据源来核对权限码（拼错注解不会报错，必须查库）。 */
    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    private JdbcTemplate jdbc() {
        if (jdbc == null) {
            jdbc = new JdbcTemplate(dataSource);
        }
        return jdbc;
    }

    // ==================== 工具 ====================

    /** 是否带任一 Spring MVC 请求映射注解。 */
    private static boolean isMapped(Method m) {
        return m.isAnnotationPresent(RequestMapping.class)
                || m.isAnnotationPresent(GetMapping.class)
                || m.isAnnotationPresent(PostMapping.class)
                || m.isAnnotationPresent(PutMapping.class)
                || m.isAnnotationPresent(DeleteMapping.class)
                || m.isAnnotationPresent(PatchMapping.class);
    }

    /** 该类里所有"接口方法"（带映射注解的，按方法名排序，保证输出稳定）。 */
    private static List<Method> mappedMethods(Class<?> clazz) {
        List<Method> list = new ArrayList<>();
        for (Method m : clazz.getDeclaredMethods()) {
            if (isMapped(m)) {
                list.add(m);
            }
        }
        list.sort((a, b) -> a.getName().compareTo(b.getName()));
        return list;
    }

    /** 是否写接口（POST / PUT / DELETE / PATCH）。GET 一律算读接口。 */
    private static boolean isWrite(Method m) {
        if (m.isAnnotationPresent(GetMapping.class)) {
            return false;
        }
        if (m.isAnnotationPresent(PostMapping.class)
                || m.isAnnotationPresent(PutMapping.class)
                || m.isAnnotationPresent(DeleteMapping.class)
                || m.isAnnotationPresent(PatchMapping.class)) {
            return true;
        }
        RequestMapping rm = m.getAnnotation(RequestMapping.class);
        if (rm != null) {
            for (RequestMethod method : rm.method()) {
                if (method != RequestMethod.GET && method != RequestMethod.HEAD) {
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    /** 人类可读的 HTTP 动词，用于打印清单。 */
    private static String verb(Method m) {
        if (m.isAnnotationPresent(GetMapping.class)) return "GET";
        if (m.isAnnotationPresent(PostMapping.class)) return "POST";
        if (m.isAnnotationPresent(PutMapping.class)) return "PUT";
        if (m.isAnnotationPresent(DeleteMapping.class)) return "DELETE";
        if (m.isAnnotationPresent(PatchMapping.class)) return "PATCH";
        RequestMapping rm = m.getAnnotation(RequestMapping.class);
        return rm == null ? "?" : Arrays.toString(rm.method());
    }

    /** 库表里真实存在的全部权限码。 */
    private Set<String> permissionCodesInDb() {
        List<String> codes = jdbc().queryForList(
                "SELECT permission_code FROM sys_permission WHERE deleted = 0", String.class);
        return new HashSet<>(codes);
    }

    // ==================== 1. 文章模块：零豁免 ====================

    /**
     * 文章模块每个接口都必须有 {@code @RequirePermission}，且权限码在库表里存在、属于 {@code article:} 域。
     *
     * <p>这条同时防两类事：漏加注解（安全缺口），和写了库里不存在的权限码
     * （{@code PermissionAspect} 会认为"任何人都缺这个权限"，于是连 admin 都被 403 ——
     * 本项目在契约 §1.3 的 {@code article:edit} 上踩过这个坑）。
     */
    @Test
    public void testEveryArticleEndpointHasExistingPermissionCode() {
        Set<String> codesInDb = permissionCodesInDb();
        assertFalse("sys_permission 表里一条权限码都没有，环境不对", codesInDb.isEmpty());

        List<Method> methods = mappedMethods(ARTICLE_CONTROLLER);
        assertTrue("ArticleController 里一个接口都没反射到，测试本身有问题", methods.size() >= 7);

        StringBuilder inventory = new StringBuilder();
        for (Method m : methods) {
            RequirePermission rp = m.getAnnotation(RequirePermission.class);
            assertNotNull("⚠️ " + m.getName() + " 没有 @RequirePermission —— 文章模块不允许有豁免接口",
                    rp);
            assertTrue("@" + m.getName() + " 的权限码数组为空", rp.value().length > 0);

            for (String code : rp.value()) {
                assertFalse(m.getName() + " 的权限码是空白串", code == null || code.trim().isEmpty());
                assertTrue("⚠️ " + m.getName() + " 用了库里不存在的权限码「" + code
                                + "」—— PermissionAspect 会认为所有角色都缺它，连 admin 都会被 403。"
                                + "库表实际有：" + new TreeSet<>(codesInDb),
                        codesInDb.contains(code));
                assertTrue(m.getName() + " 的权限码「" + code + "」不在 article: 域内",
                        code.startsWith(ARTICLE_DOMAIN));
            }
            inventory.append(String.format("  %-5s %-22s → %s%n",
                    verb(m), m.getName(), Arrays.toString(rp.value())));
        }

        System.out.println("[S12] 文章模块接口权限清单（共 " + methods.size() + " 个，零豁免）：");
        System.out.print(inventory);
    }

    /**
     * 写接口必须有 {@code @OperLog}，读接口必须<b>没有</b>。
     *
     * <p>两个方向都要断言：只查"写接口有没有日志"会漏掉反向错误
     * （给 GET 也加上 {@code @OperLog}，把 {@code sys_oper_log} 迅速撑爆）。
     * S11 已经把这条口径写进注释，这里把它变成可执行的判据。
     */
    @Test
    public void testWriteEndpointsLogAndReadEndpointsDoNot() {
        List<Method> methods = mappedMethods(ARTICLE_CONTROLLER);
        int writes = 0;
        int reads = 0;

        for (Method m : methods) {
            boolean write = isWrite(m);
            boolean hasOperLog = m.isAnnotationPresent(OperLog.class);
            if (write) {
                writes++;
                assertTrue("⚠️ 写接口 " + m.getName() + " 没有 @OperLog —— 谁改了数据将无法追责",
                        hasOperLog);
                OperLog ol = m.getAnnotation(OperLog.class);
                assertNotNull(ol);
                assertFalse("写接口 " + m.getName() + " 的 @OperLog.module 为空",
                        ol.module() == null || ol.module().trim().isEmpty());
                assertNotNull(m.getName() + " 的 @OperLog.type 为空", ol.type());
            } else {
                reads++;
                assertFalse("⚠️ 读接口 " + m.getName() + " 不该有 @OperLog —— "
                                + "列表页一点就是几十条，会把 sys_oper_log 迅速撑爆",
                        hasOperLog);
            }
        }

        assertTrue("写接口一个都没反射到，测试本身有问题", writes >= 5);
        assertTrue("读接口一个都没反射到，测试本身有问题", reads >= 2);
        System.out.println("[S12] 文章模块：写接口 " + writes + " 个（都有 @OperLog），读接口 "
                + reads + " 个（都没有 @OperLog）");
    }

    // ==================== 2. 全项目：没有权限注解的接口＝豁免清单 ====================

    /**
     * 遍历全部控制器，断言"没有 {@code @RequirePermission} 的接口"正好等于 {@link #EXEMPT_METHODS}。
     *
     * <p>这条是防"新加写接口时忘了加权限注解"的兜底：新接口一旦漏加，
     * 它就会出现在"实际无注解集合"里而不在豁免清单里，断言立刻失败。
     */
    @Test
    public void testUnannotatedEndpointsEqualToExemptionList() {
        Set<String> actuallyUnannotated = new TreeSet<>();
        Set<String> annotated = new TreeSet<>();

        for (Class<?> clazz : ALL_CONTROLLERS) {
            for (Method m : mappedMethods(clazz)) {
                String key = clazz.getSimpleName() + "#" + m.getName();
                if (m.isAnnotationPresent(RequirePermission.class)) {
                    annotated.add(key);
                } else {
                    actuallyUnannotated.add(key);
                }
            }
        }

        // 豁免清单与实际集合必须完全一致（双向比对：多了说明该加注解，少了说明清单过期）
        assertEquals("⚠️ 无权限注解的接口与豁免清单不一致。多的说明该加 @RequirePermission，"
                        + "少的说明清单该删（接口已不再存在或已加注解）",
                new TreeSet<>(allPermissionFreeMethods()), actuallyUnannotated);

        // 豁免清单里不许出现"其实有注解"的项（写错了或注解后来补上了）
        for (String e : EXEMPT_METHODS) {
            assertFalse("豁免清单里的 " + e + " 其实已经带了 @RequirePermission，应从清单删除",
                    annotated.contains(e));
        }

        System.out.println("[S12] 全项目控制器接口：有权限注解 " + annotated.size()
                + " 个，刻意豁免 " + actuallyUnannotated.size() + " 个");
        System.out.println("[S12] 豁免明细（必须都是探针 / 认证入口 / 主干自测）：");
        for (String e : actuallyUnannotated) {
            System.out.println("       " + e);
        }
    }

    /**
     * 豁免清单里的名字必须都能反射到真实方法 —— 防止"接口删了清单没删"导致清单虚胖。
     */
    @Test
    public void testExemptionListEntriesStillExist() {
        Set<String> allMapped = new TreeSet<>();
        for (Class<?> clazz : ALL_CONTROLLERS) {
            for (Method m : mappedMethods(clazz)) {
                allMapped.add(clazz.getSimpleName() + "#" + m.getName());
            }
        }
        for (String e : EXEMPT_METHODS) {
            assertTrue("豁免清单里的 " + e + " 反射不到对应方法（接口已删或改名？）",
                    allMapped.contains(e));
        }
        System.out.println("[S12] 豁免清单 " + EXEMPT_METHODS.size() + " 项全部对应到真实接口");
    }

    // ==================== 3. 文章域权限码是否被用满（S20 起收紧为强制） ====================

    /**
     * 断言文章域 9 个权限码<b>全部</b>被接口用到。
     *
     * <p>这条在 S12 落地时是"只打印、不强制"的 —— 当时
     * {@code article:publish/withdraw/manage/delete} 对应的接口还没做，
     * 断言"用满"必然红。S12 的注释写着"等 S15 做完可以改成 {@code assertEquals} 收紧"。
     *
     * <p>⚠️ S20 才真正收得动，因为 {@code article:delete} 是<b>最后一个</b>没接口的码：
     * 它对应的 {@code DELETE /api/v1/articles/{id}} 契约里从 S05 就写着，
     * 但代码一直没实现（前端列表页的「删除」按钮因此点了 404，S20 回归登记为 D-13）。
     * S20 补齐后这 9 个码终于一一对应到端点，于是把宽松断言换成 {@link #assertEquals}。
     *
     * <p>收紧之后，这条用例的价值从"记录差距"变成"防止漂移"：
     * 将来若有人删掉某个端点的 {@code @RequirePermission}，
     * 或者库里少了一个权限码，这里会立刻红。
     */
    @Test
    public void testAllArticlePermissionCodesAreUsed() {
        Set<String> inDb = new TreeSet<>(permissionCodesInDb());
        Set<String> expectedArticleDomain = new TreeSet<>(Arrays.asList(
                "article:view", "article:create", "article:update", "article:submit",
                "article:audit", "article:publish", "article:withdraw",
                "article:manage", "article:delete"));

        Set<String> articleCodesInDb = new TreeSet<>();
        for (String c : inDb) {
            if (c.startsWith(ARTICLE_DOMAIN)) {
                articleCodesInDb.add(c);
            }
        }
        assertEquals("库表 article: 域权限码与预期不符（加了/删了权限码？请同步本测试与契约）",
                expectedArticleDomain, articleCodesInDb);

        Set<String> used = new HashSet<>();
        for (Method m : mappedMethods(ARTICLE_CONTROLLER)) {
            RequirePermission rp = m.getAnnotation(RequirePermission.class);
            if (rp != null) {
                Collections.addAll(used, rp.value());
            }
        }

        Set<String> unused = new TreeSet<>(expectedArticleDomain);
        unused.removeAll(used);

        System.out.println("[S12] article: 域权限码共 " + expectedArticleDomain.size()
                + " 个，已被接口使用 " + used.size() + " 个");
        System.out.println("[S20] 未被任何接口使用的权限码：" + (unused.isEmpty() ? "（无）" : unused));

        assertTrue("article:create 没被任何接口使用", used.contains("article:create"));
        assertTrue("article:update 没被任何接口使用", used.contains("article:update"));
        assertTrue("article:submit 没被任何接口使用", used.contains("article:submit"));
        assertTrue("article:audit 没被任何接口使用", used.contains("article:audit"));
        assertTrue("article:view 没被任何接口使用", used.contains("article:view"));

        // ★ S20 收紧：9 个码必须全部落到端点上，一个都不许剩
        assertEquals("文章域权限码应全部被接口使用（有码无接口说明契约里的端点还没做）",
                expectedArticleDomain, used);
    }

    // ==================== 4. 全业务域：权限码域内 + 写记日志读不记（S24 新增） ====================

    /**
     * 把 S12 在文章域立的两条规则（<b>权限码必须存在且不跨域</b>、
     * <b>写接口记日志 / 读接口不记</b>）推广到 S24 新增的四个域。
     *
     * <h3>为什么必须在 S24 补这条</h3>
     * <p>S12 的两条断言都<b>只遍历 {@code ArticleController}</b>。
     * 于是新增的分类 / 标签 / 日志 / 报表四个控制器处在"没人管"的状态：
     * 漏加 {@code @RequirePermission}、把 {@code category:manage} 写成
     * {@code article:manage}、给 GET 加上 {@code @OperLog}…… 这些错都<b>不会</b>
     * 让既有测试变红。而它们的后果分别是：接口对所有人开放 /
     * 权限边界形同虚设 / 日志表被查询刷爆。
     *
     * <h3>三件事一起断言</h3>
     * <ol>
     *   <li>每个端点都有 {@code @RequirePermission}（业务域零豁免）；</li>
     *   <li>权限码<b>真实存在于 {@code sys_permission}</b>
     *       （拼错不会报错，只会让所有角色都缺权限、连 admin 都被 403）；</li>
     *   <li>权限码<b>落在本域的段位内</b>（{@code category:} / {@code log:}
     *       / {@code report:}），防止抄代码时抄出一个跨域权限码。</li>
     * </ol>
     *
     * <p>再叠加读写的 {@code @OperLog} 双向断言 —— 与文章域的那条口径完全一致。
     */
    @Test
    public void testEveryBusinessEndpointHasDomainPermissionAndCorrectOperLog() {
        Set<String> codesInDb = permissionCodesInDb();
        assertFalse("sys_permission 表里一条权限码都没有，环境不对", codesInDb.isEmpty());

        int writeCount = 0;
        int readCount = 0;
        StringBuilder inventory = new StringBuilder();

        for (java.util.Map.Entry<Class<?>, String> entry : DOMAIN_PREFIX.entrySet()) {
            Class<?> clazz = entry.getKey();
            String prefix = entry.getValue();
            List<Method> methods = mappedMethods(clazz);
            assertFalse(clazz.getSimpleName() + " 里一个接口都没反射到，测试本身有问题",
                    methods.isEmpty());

            for (Method m : methods) {
                String key = clazz.getSimpleName() + "#" + m.getName();
                if (allPermissionFreeMethods().contains(key)) {
                    // 下拉 / 本人资源型接口：已在上面两组清单里登记过理由，这里不重复要求固定权限码
                    continue;
                }
                RequirePermission rp = m.getAnnotation(RequirePermission.class);
                assertNotNull("⚠️ " + clazz.getSimpleName() + "#" + m.getName()
                        + " 没有 @RequirePermission —— 业务域不允许有豁免接口", rp);
                assertTrue("@" + m.getName() + " 的权限码数组为空", rp.value().length > 0);

                for (String code : rp.value()) {
                    assertFalse(m.getName() + " 的权限码是空白串",
                            code == null || code.trim().isEmpty());
                    assertTrue("⚠️ " + m.getName() + " 用了库里不存在的权限码「" + code
                                    + "」—— 库表实际有：" + new TreeSet<>(codesInDb),
                            codesInDb.contains(code));
                    assertTrue("⚠️ " + m.getName() + " 的权限码「" + code + "」不在 " + prefix
                                    + " 域内 —— 跨域用权限码会让权限边界失效（抄代码时最容易犯）",
                            code.startsWith(prefix));
                }

                boolean write = isWrite(m);
                boolean hasOperLog = m.isAnnotationPresent(OperLog.class);
                if (write) {
                    writeCount++;
                    assertTrue("⚠️ 写接口 " + m.getName() + " 没有 @OperLog —— 谁改了数据将无法追责",
                            hasOperLog);
                    OperLog ol = m.getAnnotation(OperLog.class);
                    assertNotNull(ol);
                    assertFalse("写接口 " + m.getName() + " 的 @OperLog.module 为空",
                            ol.module() == null || ol.module().trim().isEmpty());
                    assertNotNull(m.getName() + " 的 @OperLog.type 为空", ol.type());
                } else {
                    readCount++;
                    // 下载 / 导出这类"读接口"是有价值的审计动作（谁把数据拉走了），
                    // 所以 @OperLog.type()==EXPORT 的读接口放行；其余读接口一律不许记日志
                    // —— 日志查询类接口若记日志会形成自我放大。
                    boolean auditedExportRead = hasOperLog && m.getAnnotation(OperLog.class).type()
                            == com.lab.cms.common.enums.OperType.EXPORT;
                    assertTrue("⚠️ 读接口 " + m.getName() + " 不该有 @OperLog —— "
                                    + "查询日志类接口若记日志会形成自我放大"
                                    + "（下载/导出类读接口是例外：那是有价值的审计动作）",
                            !hasOperLog || auditedExportRead);
                }
                inventory.append(String.format("  %-6s %-22s → %s%n",
                        verb(m), m.getName(), Arrays.toString(rp.value())));
            }
        }

        assertTrue("写接口一个都没反射到，测试本身有问题", writeCount >= 10);
        assertTrue("读接口一个都没反射到，测试本身有问题", readCount >= 8);
        System.out.println("[S24] 全业务域接口清单（写 " + writeCount + " 个带 @OperLog，读 "
                + readCount + " 个不带）：");
        System.out.print(inventory);
    }
}
