# cms-memberC AI 交互记录（AI 辅助开发过程留痕）

> 用途：课程评分点「AI 合理应用（2 分）」的过程证据
> 工程：`G:\ds\cms-memberC`（业务域三｜用户角色权限与授权审批）
> 记录范围：从读环境基线到 159 项冒烟全绿的完整开发过程

---

## 一、使用方式（AI 干什么、人干什么）

### 1.1 环境基线

以团队仓库 `byzpol/mybatis-project`（主工程 `cms-mis`）为**唯一环境基线**，不另立规矩：

| 基线项 | 取值 |
|---|---|
| Spring / SpringMVC | 5.3.31（**javax**.servlet，不是 jakarta） |
| 容器 | Tomcat 9.x（Servlet 4.0） |
| JDK | 编译 `release 21`（本机 JDK 25 运行） |
| 持久层 | MyBatis-Plus 3.5.5（非 Boot，手写 `MybatisSqlSessionFactoryBean`）+ mybatis-spring 2.1.2 |
| 连接池 | Druid 1.2.20 |
| 包名 | `com.lab.cms`（controller / service / mapper / entity / dto / vo / aspect / config / common） |
| 架构 | 双容器（`SpringConfig` 根容器 + `SpringMvcConfig` 子容器）、`WebAppInitializer` 替代 web.xml |
| 契约 | `Result{code,message,data,timestamp}` + `PageResult{records,total,current,size,pages}` + `PageQuery{page,size,sortField,sortOrder}` |

### 1.2 分工

| 角色（AI） | 角色（人） |
|---|---|
| 检索仓库既有约定（双容器写法、切面注册方式、`Result`/`PageQuery` 语义、注释风格） | 划定需求边界（本域只做用户/角色/权限/部门/审批/日志，不碰内容域 CRUD） |
| 生成骨架代码（entity / mapper / dto / vo / controller / service / aspect） | 定义验收标准（159 项冒烟要点、74 个单测覆盖点、"授权即时生效"必须可演示） |
| 编写 SQL（`sql/init.sql` 建表 + 演示数据 + 角色授权）、PowerShell 冒烟脚本、四份文档 | 代码审阅（错误码语义、状态机边界、安全底线、SQL 注入面、并发与缓存一致性） |
| 提出 2~3 个方案并给出取舍理由 | 拍板方案，并对 AI 的结论做实测核验 |

### 1.3 使用原则（写在前面，便于评分对齐）

1. **AI 不产生"事实"**：所有端点数、字段名、错误码、权限码都以**源码/SQL 为唯一真相**，AI 输出的清单必须回到代码里逐条核对。
2. **AI 不替代验收**：AI 说"应该没问题"不算通过，只有 `mvn test` 与 `tools/smoke-test.ps1` 的输出算通过。
3. **AI 的不确定要显式标注**：拿不准的一律写"待核"或"推断"，不允许编造端点、字段、错误码（本文第五节专门记录哪些结论是实测、哪些是推断）。

---

## 二、关键交互记录（8 轮）

| 轮次 | 提问要点 | AI 输出 | 人工判断与改动 |
|---|---|---|---|
| **R1** | "读 `byzpol/mybatis-project` 的双容器配置，本域要按同样的方式起容器：根容器管数据源/事务/Service，子容器管 Controller/拦截器，切面注册在哪一层？" | 给出 `ServletContainersInitConfig extends AbstractAnnotationConfigDispatcherServletInitializer` 三件套（root=`SpringConfig`、servlet=`SpringMvcConfig`、mapping=`/`）；指出 `SpringConfig` 扫全包、`SpringMvcConfig` 只 includeFilter `@Controller` 并 `useDefaultFilters=false`；建议三个切面在**子容器** `@Import` | **采纳骨架，修正一处**：AI 最初把 `PermissionAspect`/`OperLogAspect` 只放在根容器，实测发现加在 Controller 方法上的注解**静默不生效**（不报错、只是不拦），改为在 `SpringMvcConfig` 上 `@EnableAspectJAutoProxy + @Import({PermissionAspect.class, OperLogAspect.class})`。另补 `createDispatcherServlet` 覆写，令 `throwExceptionIfNoHandlerFound=true`，否则 404 返回 Tomcat HTML 页而不是统一 JSON |
| **R2** | "数据权限（本部门/本部门及以下/仅本人）该在 SQL 里过滤，还是查出来在内存里过滤？" | 两个方案：A. 拼 SQL（`dept_id IN (...)`）；B. 查全量再内存筛。明确推荐 A，理由：内存过滤会让 `total`/分页条数错、且数据量大时全表扫；并给出 `@DataScope` 注解 + `DataScopeAspect` 算条件 + `DataScopeHelper` 落 Wrapper 的结构 | **采纳 A，但补充安全底线**：AI 初版在"部门解析为空"时直接 `return wrapper`（等于不过滤 = 看到全量）。人工要求改成**退化为"仅本人"，绝不退化为"全部"**，并写成单测 `安全底线_部门为空时退化为仅本人而不是全量`。另要求 `DataScopeAspect` 必须 `finally { DataScopeContext.clear() }`（Tomcat 线程复用会串数据） |
| **R3** | "逻辑删除 + 联合唯一索引怎么配？`uk(username)` 会不会让软删掉的用户名再也注册不了？" | 指出冲突：逻辑删除后行还在，`uk(username)` 会让同名无法再插入。给出三种解法：① 唯一索引带 `deleted` 末列（`uk_username(username, deleted)`）；② `deleted` 存时间戳/id 而非 0/1；③ 应用层判重。推荐 ①+③ 组合 | **采纳 ①+③，并补一个坑**：`deleted` 用 0/1 时，**同一用户名被软删两次**仍会撞唯一索引（两次都是 `(name,1)`）。处理：应用层 `selectByUsername` 已先判重（返回 13002），且本域不允许"删了同名再删一次"的路径；在 `init.sql` 注释里写明该取舍。另 `sys_apply_approval.apply_no` **不带 deleted**（工单号永不复用），这是有意的差异 |
| **R4** | "审批状态机（0 已申请 / 1 审批中 / 2 已通过 / 3 已驳回 / 4 已撤销）该集中定义还是每个接口各写 if？" | 推荐集中：`ApplyStatus` 枚举里放 `canTransitTo(target)`，Service 只调一句 `assertCanTransit`；给出合法边仅 4 条，终态不可回退 | **采纳，但改了一处业务语义**：AI 的初版严格禁止 `0 → 3`（必须先领取再驳回），实测答辩流程里"一键驳回"更自然。人工决定：状态机**不放宽**（`ApplyStatusTest` 10 条断言原样保留），而在 `audit()` 入口对"未领取"做**自动认领**（通过/驳回都把 approver 写成本人），把"入口语义"和"状态规则"分开。这是本项目"集中判断"之外唯一的人工业务改动 |
| **R5** | "权限缓存失效的粒度该按用户还是按角色？改一个角色会影响很多人。" | 分析两条路径：按用户 `evict(userId)` 精确但要在"改角色授权"时遍历该角色下所有用户；按角色 `evictByRoleId` 语义对但实现上仍是一次遍历。给出结论：**两条都要有**——用户维度变化（分配角色/禁用/删除/登出）用 `evict(userId)`；角色维度变化（角色授权/回收、权限变更工单）用 `evictByRoleId(roleId)`（内部查 `userIds` 逐个 `evict`）；再叠 300s TTL 兜底 | **采纳，补两点**：① `logout` 也要 `evict`（否则"退出后旧权限残留"）；② 缓存**只缓存 userId → 权限集**，Session 里**不再存权限快照**（这是"即时生效"能成立的前提）。反例：团队主工程把权限放 Session，改权限必须重登——这正是本域 C-07 要解决的问题 |
| **R6** | "工单分页要 JOIN 4 张表带出申请人/目标用户/目标角色/审批人昵称，用 MP 的 `selectPage` 会不会和 GROUP BY 打架？" | 说明两个坑：① MP 分页插件默认会优化 `count` 语句，遇到 `GROUP BY`/多表 JOIN 时 count 可能算错行数，需要显式写 count SQL 或改用自定义 XML；② 不要在 `<select>` 里写 `ORDER BY`，否则和 `PageQuery.toMpPage()` 的排序叠加冲突 | **采纳并落地**：工单分页写成 **自定义 XML** `selectApplyPage`（4 个 `LEFT JOIN`，`<where>` 动态条件，**不写 ORDER BY**，排序统一交给 `PageQuery.toMpPage()`）；看板统计改成**一条** `SUM(CASE WHEN ...)` 聚合 SQL，避免 6 次 count 往返；`checkSortFieldIn("id","create_time","approve_time")` 做列名白名单 |
| **R7** | "冒烟脚本在 Windows PowerShell 5.1 下语法报错、中文乱码，脚本本身有问题吗？" | 判断不是脚本逻辑问题：Windows PowerShell 5.1 对**无 BOM** 的 `.ps1` 按系统 ANSI 代码页解码，中文注释与字符串被错误解码后引发解析失败；`pwsh` 7.x 默认按 UTF-8 读所以正常 | **采纳**：脚本另存为 **UTF-8 with BOM**，并在文件头注释固定运行命令 `powershell -ExecutionPolicy Bypass -File .\tools\smoke-test.ps1`。教训记入缺陷记录第 4 条 |
| **R8** | "给我一份错误码表，只列本域实际会返回的，13xxx 里哪些是真的在用？" | 给出 13001~13024 的用途猜测清单 | **AI 输出被人工否决，全部回源码核对**：实测发现 **13008 `APPLY_APPROVAL_ALREADY_HANDLED` 全工程无抛出点**（重复审批实际走状态机 `13012`），`13009` 只用于"给自己分配角色"、`13010` 只用于"改 `ROLE_ADMIN` 授权/对 `ROLE_ADMIN` 提权限变更"。文档里单列一节"定义但本域未使用"的码，避免前端按 13008 写分支而后端永不返回。这一步是"AI 合理应用"和"AI 代替思考"的分界线 |

---

## 三、AI 产出的可信度核验

### 3.1 经过实测的结论（可复现）

| 结论 | 核验方式 | 证据 |
|---|---|---|
| 接口契约（80 个端点、路径、权限码、字段）与源码一致 | 逐个 Controller 数 `@GetMapping/@PostMapping/@PutMapping/@DeleteMapping`，并回 `dto`/`vo` 核字段 | 59 = 6+11+11+8+6+13+4；文档端点表逐条可点回源码 |
| 认证/越权/数据权限/审批链路行为符合预期 | `tools\smoke-test.ps1` 实跑 | **PASS 159 / FAIL 0 / 合计 159**（`tools\smoke-test-output.txt`） |
| 状态机 4 条合法边、终态不可回退 | `mvn test` → `ApplyStatusTest` 10 用例 | `target\surefire-reports\com.lab.cms.common.enums.ApplyStatusTest.txt` |
| 数据权限"解析不到部门不退化为全部" | `mvn test` → `DataScopeHelperTest` 7 用例 | 同目录 surefire 报告 |
| 种子口令 `123456` 能匹配 `init.sql` 的 BCrypt 密文 | `mvn test` → `PasswordSeedTest` 4 用例 | 同目录 surefire 报告 |
| 树构建不丢孤儿节点、空输入不 NPE | `mvn test` → `TreeUtilTest` 4 用例 | 同目录 surefire 报告 |
| 双容器确实起来了、切面已注册 | Tomcat 启动日志 | `Root WebApplicationContext initialized in 3476 ms` → `Initializing Servlet 'dispatcher'` → `Completed initialization in 177 ms` |
| 业务码 >599 时 HTTP 仍 200 | 直接 curl 实测 | `GET /api/v1/depts/99999` → `HTTP 200 {"code":13015,...}` |
| 401/403/400/404/405 会同步 HTTP 状态码 | 直接 curl 实测 | 401 无 Cookie、403 缺权限码、400 校验失败、404 错路径、405 错方法 |
| 授权/回收同会话即时生效 | 冒烟第 10 组 | 授权前 403 → 授权后 200 → 回收后 403（全程未重登） |

### 3.2 属于推断、未经实测的结论（如实标注）

| 结论 | 性质 | 说明 |
|---|---|---|
| "多实例部署需要 Redis" | **推断**（工程共识 + 代码结构推得） | 本工程只在单机 Tomcat 上跑过；`ConcurrentHashMap` 天然不跨 JVM。没有做过多实例实验，属设计层面的必然推论，不是实测结论 |
| "工单号并发在多实例下会撞唯一索引" | **推断** | `nextApplyNo()` 是 `private synchronized`，只能保证单 JVM 内互斥；未做压测验证 |
| "缓存 TTL 300s 足够兜底" | **取值判断**，非实测 | 300 秒是经验值；只验证了"显式失效路径都能生效"，没有验证"漏失效时 5 分钟自愈" |
| "内存过滤会让分页 total 错" | **架构推断** | 逻辑上必然（先分页后过滤），本工程按"SQL 层过滤"实现，没有做内存过滤的对照实验 |
| Druid 连接池参数调优建议 | **默认值沿用** | 5/5/20 取自基线工程，未做压测 |
| `CUSTOM`（档位 2）数据范围语义 | **简化实现** | 直接按本部门子树处理，未实现"角色-部门"中间表，文档"已知限制"第 4 条已声明 |

### 3.3 核验流程（可复用）

```
AI 产出 → ① 回源码逐条对（端点/字段/错误码/权限码）
        → ② mvn test（74 个单测，纯逻辑，秒级）
        → ③ mvn clean package + 部署 + 启动日志三行确认
        → ④ tools\smoke-test.ps1（159 项，覆盖跨请求的状态变化）
        → ⑤ 对"拿不准的"直接在运行中的实例上 curl 一次，用真实响应定稿文档
```

> 第 ⑤ 步是本工程文档能"不编造"的关键：`docs\接口文档.md` 与 `docs\联调与自测报告.md` 里的 JSON 样例全部来自真实响应（时间戳随运行时刻变化属正常）。

---

## 四、人工修正清单

AI 生成/建议、由人工判断后修改的条目（按影响面排序）：

| # | 条目 | AI 原始输出 | 人工修正 | 后果（若不改） |
|---|---|---|---|---|
| 1 | **补 `system:user:list` 授权** | `init.sql` 给 `ROLE_CHIEF`/`ROLE_EDITOR` 只配了 `data_scope` 与内容域功能点 | 在两角色授权里补 `system:user:list`（权限 id 20） | 数据权限演示直接 403，"看到 4 行 / 2 行"讲不出来；暴露"权限码层"与"数据范围层"被混为一谈 |
| 2 | **驳回自动认领** | 严格状态机：`0 → 3` 非法，必须先领取 | `audit()` 对 `status=0` 放行通过/驳回并写入 `approver_id`（自动认领）；`status=1` 仍走 `assertCanTransit` | "一键驳回"永远 13012，答辩演示卡住；或被迫放宽状态机导致"审批人是谁"说不清 |
| 3 | **冒烟脚本 UTF-8 with BOM** | 脚本按 UTF-8 无 BOM 保存 | 另存为 UTF-8 with BOM，并在头注释给出运行命令 | Windows PowerShell 5.1 下解析失败/中文乱码，被误判为"服务端挂了" |
| 4 | **`BaseService` / `BaseServiceImpl` 漏引** | 按基线约定生成了 `base/BaseService.java`、`base/BaseServiceImpl.java`，但各域 `UserService`、`RoleService`… 未 `extends BaseService<T>`，实现类也未 `extends BaseServiceImpl<M,T>` | 判断：本域查询大量依赖 `QueryWrapper` + 自定义 XML（`selectUserPage`/`selectApplyPage`/`selectStats`），MP 的 `IService` 通用方法基本用不上；**登记为已知偏离**，暂不强行继承，避免为"形式一致"引入无用继承 | 与基线工程约定不一致，合并主工程时需统一；已在本文与自测报告中显式登记，不掩盖 |
| 5 | **`audit()` 里状态判断顺序** | 先把"驳回必须填意见"（13013）校验，再做状态机校验 | 调整为：身份（13023）→ 参数（400）→ **状态机（13012）** → 意见（13013） | 对"已通过"的工单发驳回，会先报 13013"必须填意见"，把真实原因（13012 状态非法）掩盖成参数问题，前端提示完全跑偏 |
| 6 | **数据权限空部门兜底** | 解析不到部门时 `return wrapper`（不过滤） | 退化为"仅本人"（按 `create_by`），并加单测钉住 | 无部门用户 + 部门类档位 = 看到全量数据，是最典型的水平越权缺口 |
| 7 | **`PermissionAspect` 注册到子容器** | 切面只注册在根容器 | 在 `SpringMvcConfig` 上 `@EnableAspectJAutoProxy + @Import` 两个切面 | `@RequirePermission` 全部静默失效（不报错），越权防护等于没有 |
| 8 | **错误码表剔掉 13008** | 给出 13001~13024 全表并默认全部在用 | 回源码核对后确认 **13008 无抛出点**，单列"定义但未使用" | 前端按 13008 写"已处理"分支，后端永不返回该码，联调时反复确认"是不是没触发" |
| 9 | **`GROUP_CONCAT` 改用多行返回** | 登录查权限码用 `GROUP_CONCAT(DISTINCT permission_code)` 一次拼成字符串（AI 的常见写法，省一次结果集解析） | 改成 `SELECT DISTINCT permission_code` 返回 `List<String>`，Java 侧聚合成 `Set`；并加两条冒烟断言（69 个、含末位 `report:export`） | `group_concat_max_len` 默认 1024 字节，69 个权限码正好撞线，admin 只剩 63 个 —— 不报错，只表现为"某些接口莫名 403" |
| 10 | **管理员建号补口令校验** | `create()` 只做编码不做强度校验（注册/改密/重置都做了） | 在 `UserServiceImpl#create` 补 `passwordPolicyService.validate(...)` | 口令策略可从「新建用户」这条最常用入口被整体绕过；冒烟没覆盖，压测抓到 |
| 11 | **口令判定改片段级** | 连续/重复判断写成「整串」语义，`abcdefg1`、`aaaaaaaa1`、`password1` 全部漏过 | 连续 ≥4 位 / 重复 ≥4 位片段判定 + 字典子串匹配（仅 ≥6 字的词） | 弱口令实际能通过，策略形同虚设；由单测三项反向用例钉住 |
| 12 | **逻辑删除改墓碑命名** | `deleteById` 直接置 `deleted=1`，忽略 `uk_xxx(code, deleted)` 只容一条已删记录 | 用户/角色/权限三处删除改为「置删除 + 业务键改名为 原名_del_id」 | 建→删→再建→再删 的第二次删除必然 1062；压测第二轮才暴露 |
| 13 | **Mapper XML 追加语句时覆盖了原语句** | 用"整段替换"的方式追加 `insertTemporaryBatch`，把同文件的 `insertBatch` 一起顶掉了 | 补回原语句，并约定"改 XML 前后各数一次 statement id" | 编译与启动都正常，只有审批接口 500（`Invalid bound statement`）；冒烟第 8 组抓到 |
| 14 | **码值字典改服务端下发** | 码值映射散在前端页面里（applyType=1 是角色申请…） | 新增 `GET /system/dicts`，从枚举现场生成 | 后端加类型（如临时授权=4）时前端不会自动跟上，页面显示空白 |
| 15 | **审批加乐观锁** | 只靠状态机判断，两个人同时点审批理论上都能读到 status=1 | 工单表加 `version` + `@Version`，`updateById` 拿 0 行则报 13008 | 同一张工单可能被执行两次授权；这是并发正确性问题，不是功能问题 |
| 16 | **detail() 手工 copy 漏字段** | `ApplyDetailVO` 逐字段从 `ApplyVO` 搬，加 `version` 时忘了搬 | 补一行 set；并把「加字段要搜所有 copy 点」写进规范 | 乐观锁本身生效，但接口里看不到版本号，压测断言直接失败 |
| 17 | **CSV 数据行补换行** | 写文件循环里只写单元格、没写行结束符（表头写了） | 两处循环补上 CRLF 写入 | 任务显示 6 行、下载只有 2 行（数据全挤成一行），只有断言行数才发现 |
| 18 | **PreDestroy 换 DisposableBean** | 用了 javax.annotation.PreDestroy 关线程池 | 改实现 Spring 的 DisposableBean#destroy() | JDK 11+ 不再自带 JSR-250，编译直接失败（Boot 会帮你带依赖，裸 SSM 不会） |
| 19 | **提交任务不能包事务** | submit() 标了 @Transactional 却立刻把任务丢线程池 | 去掉事务（单条 insert 原子，提交后即可见） | 工作线程可能在提交前 select 到 null，任务永远停在"排队中"；并发经典陷阱 |

---

## 五、可复用的经验（写给下一域）

1. **让 AI 先读仓库，再写代码**：把 `Result`/`PageQuery`/双容器配置原文喂进去，产出的骨架才和主工程同构；否则会得到一套"通用 SSM 教程代码"，合并成本极高。
2. **凡"清单类"产出（端点表、错误码表、权限码表）必须回源码核对**：AI 会按"常见 CMS 的样子"补全，补出来的东西看着很像真的。R8 就是实例。
3. **凡"跨请求的状态变化"必须用脚本验证**：单元测试测不到"授权后同一会话立刻生效"，这类只能靠冒烟脚本。
4. **凡"安全性兜底分支"必须写单测**：`DataScopeHelperTest` 那条"部门为空退化为仅本人"是本工程唯一一条"防止未来重构引入越权"的护栏。
5. **把 AI 的推断显式标注**（如"多实例需 Redis"）：答辩时被追问"你验证过吗"能直接回答"这是推断，没有做过双实例实验"，比硬答可信。
