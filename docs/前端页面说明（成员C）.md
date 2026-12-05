# 前端页面说明（A / B / C / D 四域合并后的完整前端）

> 本文记录两件事：
> ① 合并到团队主工程后，**四个人负责的页面分别在哪、能做什么、用哪个权限码**；
> ② 为了让它真能跑起来（不只是能 build），改了哪几处、踩了哪些坑。
>
> 结论先放这里：合并后 `frontend/` 里除了 `views/placeholder/index.vue` 本身，
> 已经没有"占位页"了，17 个菜单页 + 3 个隐藏页全部是真实页面；
> 成员B 的**原生控制台**也一并打进 war 了（`<ctx>/console-b/`，接口层做了适配，见 §1.2.1）。
> 实测：**21 个接口全 `code=200`、18 条 SPA 深链刷新全 200、控制台 8 个静态文件全 200**，
> 权限矩阵用 editor / chief / author 三个真实账号验证过（§五，脚本 `tools/verify-merged-all.ps1`，
> 一把跑 67 项）。

---

## 一、页面清单（按域）

### 1.1 成员A —— 文章（主工程原有，本次未改）

| 路由 | 页面文件 | 说明 |
|---|---|---|
| `/articles/list` | `views/article/ArticleList.vue` | 列表、批量提交审核、上下架 |
| `/articles/mine` | `views/article/ArticleMine.vue` | 我的投稿 |
| `/articles/audit` | `views/article/ArticleAudit.vue` | 待我审核（初审/终审按钮由权限码决定） |
| `/articles/create`、`/articles/edit/:id` | `views/article/ArticleEdit.vue` | 写/改（`meta.hidden`，不进侧边栏） |
| `/articles/detail/:id` | `views/article/ArticleDetail.vue` | 详情 + 审核流水 |
| `/profile` | `views/profile/index.vue` | 个人信息（`meta.hidden`） |

### 1.2 成员B —— 分类与标签（**本次新补的前端**）

B 的后端一直在（`CategoryController` / `TagController` / `CategoryAuditController`），
但 `frontend/` 里 `categories`、`tags` 两条路由指向的是占位页。本次做了两件事：

- **(a) 补了 Vue 页面**：与全站一致的 Element Plus 风格（下表）；
- **(b) 把 B 自己的原生控制台也并进 war 了**：见 §1.2.1。

| 路由 | 页面文件 | 能做什么 |
|---|---|---|
| `/categories` | `views/category/CategoryList.vue` | 分类树（3 级）、前端筛选、新建/加子级、编辑、删除、申请启停；第二个 tab 是**分类审批**（待审批 / 历史，通过 / 驳回） |
| `/tags` | `views/tag/TagList.vue` | 标签分页查询、新建、重命名、启停、删除、**文章打标**（覆盖式） |

接口层新增 `api/modules/category.js`（分类 / 标签 / 分类审批三组，逐字段对着 VO 核过）。

#### 1.2.1 成员B 的原生控制台（`member-b/src/main/webapp`，已并入 war）

B 的"前端"其实不是 Vue 页面 —— 是 `member-b/` 里的**原生 HTML + 原生 JS 控制台**
（`index.html` + `static/js/views/{dashboard,category,audit,tag,article}.js`），
五个视图都齐：分类、分类审批、标签、文章打标、概览。它原本配 B 独立工程那套后端，
所以合并后有两条断层，都得处理：

| 断层 | 处理 |
|---|---|
| 后端路径不同：控制台打的是 `api/category/*`、`api/tag/*`、`api/article-tag/*`，而统一后端是 `/api/v1/categories`、`/api/v1/tags`、`/api/v1/category-audits` | 只改 `static/js/api.js` 一处（**视图文件一行没动**），保留原有函数名与参数，做路径 + 形状映射 |
| 它没被打进 cms-mis.war（`member-b` 不是 pom 的 module，war 的 webapp 根是 `src/main/webapp`） | 用 `maven-war-plugin` 的 `webResources` 声明进 `<ctx>/console-b/`；不用"复制进 src/main/webapp"，因为那是 vite 的 outDir，`npm run build` 会清空它 |

访问方式：先在 SPA 登录，再打开
<http://localhost:8080/cms-mis/console-b/index.html>
（SPA 的「分类管理」页右上角也放了入口按钮）。
它没有登录页，鉴权与 SPA 共用同一个 Session —— 未登录时接口返回 401，
适配层把 401 翻成"请先在主系统登录"的人话。

`api.js` 里抹平的 5 处差异（每处都在代码里写了注释）：

| # | 旧控制台的调用 | 统一后端 | 适配方式 |
|---|---|---|---|
| 1 | `PUT api/category`（id 在 body） | `PUT /categories/{id}` | 把 id 抽到路径上 |
| 2 | `POST api/category/search`（body） | `GET /categories/search`（查询参数） | 改成 GET + query |
| 3 | `PUT api/tag`（id 在 body） | `PUT /tags/{id}`，body 只认 `tagName` | 抽 id、剥多余字段 |
| 4 | `POST api/article-tag/bind` = **追加**打标 | `PUT /tags/articles/{id}` = **覆盖式** | 先读当前标签、并集后再写；`unbind` 同理（当前减一个再写） |
| 5 | `POST api/article-tag/map`（批量查标签） | 无对应端点 | 视图里没用到（已 grep 确认），返回空映射而不是发必 404 的请求 |

这层适配是真跑过的，不是纸面推理：把 `api.js` 原样加载进 Node 沙箱，用真 HTTP 打统一后端，
16 项断言全过（含"`bind` 之后文章原有标签没被清空"这条最容易踩的）。

⚠️ 这个域的口径和 C 域完全不同，页面里都写了注释，这里再强调三点：

1. **分类的写操作全是"提交审批"**，不是直改。
   `POST /categories` 插入行时状态直接是 `1 待审批`；`PUT` / `DELETE` / `POST /status`
   都只写一条 `cms_category_audit_log`，库里的行一个字节都不动。
   所以页面文案一律是"已提交审批"，不是"已保存"。
2. **分类状态是 5 态**（0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用），
   启停用 `changeType`（3 启用 / 4 停用）；**标签只有 2 态**（0 停用 / 1 启用），
   启停直接传 `status`。两个字段长得像、取值域完全不同，写错就是 400。
3. **待审批期间不能重复提交** —— 后端 `requireNoPendingApply` 对同一分类的第二张单子
   直接回 409。页面把 `status=1` 的行上"编辑 / 删除"按钮置灰，不让用户白点一次。

### 1.3 成员C —— 用户角色权限与授权审批（本域，6 个页面）

| 路由 | 页面文件 | 能做什么 |
|---|---|---|
| `/users` | `views/system/UserList.vue` | 查询（用户名/昵称/状态/部门）、新建、改资料、停用启用、重置口令、分配角色、删除、**导出 CSV**、**批量导入 CSV**（带行号错误回显） |
| `/roles` | `views/system/RoleList.vue` | 新建/改角色、启停、删除、**权限树授权**（全选 + 半选一起提交）、**数据范围**切换（5 档） |
| `/permissions` | `views/system/PermissionList.vue` | 树形展示 菜单/按钮/接口 三层、加子项、改编码、删节点（父子与引用保护由后端拦） |
| `/depts` | `views/system/DeptList.vue` | 部门树、加子部门、改负责人、删除（有子部门/有用户时后端拒） |
| `/approvals` | `views/approval/ApplyCenter.vue` | 我的申请 / 待我审批 / 全部工单 三个 tab + 顶部统计卡；发起四类申请（角色、临时授权、权限变更、回收）；审批（通过/驳回，驳回强制填理由）；撤销；详情抽屉含**流转时间线** |
| `/export-tasks` | `views/export/ExportTaskList.vue` | 提交用户/日志导出、**自动轮询进度**、下载 CSV、删除任务、清理过期与孤儿文件 |

接口层：`api/modules/system.js`（用户 / 角色 / 权限 / 部门 / 字典）、
`api/modules/approval.js`（申请审批 / 导出任务）。

### 1.4 成员D —— 日志、报表、审计、检索（页面来自 D 的分支）

| 路由 | 页面文件 | 能做什么 |
|---|---|---|
| `/logs/oper` | `views/log/OperLog.vue` | 操作日志查询、归档 |
| `/logs/login` | `views/log/LoginLog.vue` | 登录日志查询 |
| `/reports` | `views/report/ReportView.vue` | 统计概览（趋势 / 分布 / 排行） |
| `/audit/alerts` | `views/audit/AuditAlert.vue` | 审计告警（扫描 / 认领 / 处理） |
| `/search` | `views/search/ArticleSearch.vue` | 全文检索 + 高亮 |

D 的接口层 `api/modules/{log,report,audit,search,export,metadata}.js`、
`components/StatCard.vue`、`utils/{dict,format}.js` 一并带进来 ——
D 的页面依赖它们，缺一个就 build 不过。

**共用件**：所有人的页面都复用 `components/PageTable.vue`（查询 + 表格 + 分页）、
`StatusTag.vue`、`ConfirmAction.vue`、`store/user.js`（`hasPermission`）、
`api/request.js`（统一解包 + 错误提示 + 401 处理），没有各写一套。
`PageTable.vue` 这次只加了两处向后兼容的扩展（`requestConfig`、`reset` 事件），
D 的页面需要它们，老页面的行为不变。

---

## 二、菜单与权限码（以**库表实际数据**为准）

侧边栏由路由表 `meta` 生成（`meta.group` / `meta.icon` / `meta.permission`），
`store/user.js` 的 `hasPermission` 决定显示与否（超管短路恒真）。

| 菜单 | `meta.permission` | 种子里谁能看到 |
|---|---|---|
| 文章列表 / 我的投稿 | `article:view` | 全部角色 |
| 待我审核 | `article:audit` | editor / chief / admin |
| 分类管理 / 标签管理 | `category:view` | 全部角色 |
| 用户管理 | `system:user:list` | admin |
| 角色权限 | `system:role:list` | admin |
| 权限点 | `system:perm:list` | admin |
| 部门管理 | `system:dept:list` | admin |
| 审批中心 | `system:apply:submit` | 全部角色 |
| 导出任务 | `system:export:manage` | admin |
| 操作日志 / 登录日志 | `log:view` | admin / chief |
| 审计告警 | `audit:handle` | admin |
| 数据统计 | `report:view` | admin / chief |
| 文章检索 | `article:view` | 全部角色 |

⚠️ **两处口径必须按后端注解写，不能按"直觉"写**（都在页面里实测过）：

- 分类管理 / 标签管理的路由权限用 `category:view` 而不是 `category:manage`：
  只有 AUTHOR / CHIEF 的角色里没有 `manage`，挂 `manage` 会让它们连菜单都看不到。
  页面内部再按 `category:manage` 控制建/改/删按钮。
- **分类的"申请启用/停用"要求 `category:audit`**（后端 `POST /categories/status`
  上就是 `@RequirePermission("category:audit")`）。所以只有 `manage` 的 editor
  能建分类但不能提交启停 —— 按钮上给了 tooltip 说明，而不是让人点了吃 403。

**菜单只决定"给不给入口"，越权拦截在切面上**：把前端判断绕过去也拿不到数据，
§五 用 chief / author 两个账号实测过 403。

---

## 三、怎么跑起来

```bash
cd frontend
npm install                 # 首次；实测 npmmirror 源 28 秒装完 125 个包
npm run build               # 产物直接落进 ../src/main/webapp（vite.config.js 里配的）
cd ..
mvn clean package           # war 里自带 index.html + assets
# 部署 war 到 Tomcat，访问 http://localhost:8080/cms-mis/
```

⚠️ `npm run build` 会清空 `src/main/webapp`（`build.emptyOutDir = true`），
而 `META-INF/context.xml`（Cookie SameSite 配置）就在这个目录里：

```bash
cp src/main/webapp/META-INF/context.xml /tmp/ctx.bak
cd frontend && npm run build && cd ..
mkdir -p src/main/webapp/META-INF && cp /tmp/ctx.bak src/main/webapp/META-INF/context.xml
```

`src/main/webapp` 是构建产物目录（已在 `.gitignore`），不入库 —— 换机器要自己 `npm run build`。

⚠️ **必须 `mvn clean package`，不能只 `package`**：
`target/cms-mis/` 里会残留上一次构建的 `assets/*-<旧hash>.js`，
不 clean 就打进 war，Tomcat 解包后新旧 hash 混在一起（本次实测 war 里 274 个资源条目 /
应有 144 个）。

开发期用 `npm run dev`（5173，proxy 到 8080 且会改写 Set-Cookie 的 Path），
生产期前后端同源部署在 `/cms-mis` 下。

---

## 四、这次踩到 / 顺手修掉的坑

### 坑 1：合并时把静态资源映射弄丢了 —— 页面一片空白

- **现象**：war 部署成功、`/cms-mis/` 能打开，但页面上所有 js/css 404，控制台刷红。
- **根因**：`ServletContainersInitConfig` 把 DispatcherServlet 挂在 `/`，所有路径先进 SpringMVC。
  我合并时用自己的 `SpringMvcConfig` 覆盖了整份文件，`addResourceHandlers` 跟着丢了 ——
  编译不报错，只有真部署才暴露。
- **修复**：补回 `addResourceHandlers`（`/index.html` 不缓存、`/assets/**` 30 天缓存）。
- **教训**：**覆盖整个配置文件时，要把被覆盖那份的每个方法过一遍**，
  尤其是"框架接线"类方法（资源映射、消息转换器、拦截器注册）—— 它们不参与编译期检查。

### 坑 2：CSV 导入被 axios 拦截器改成了 JSON

- **现象**：批量导入用户一直 415 / 解析失败。
- **根因**：`request.js` 的请求拦截器对 POST 一律写死 `Content-Type: application/json`，
  而导入接口要的是 `text/csv`。
- **修复**：拦截器改成"调用方显式指定了 Content-Type 就不覆盖"，
  `importUsers()` 显式传 `text/csv; charset=utf-8`，timeout 放宽到 180 秒
  （500 行要逐行 BCrypt，实测 35 秒）。

### 坑 3（真缺陷，已修）：SPA 深链刷新 404

- **现象**：从菜单点进去一切正常，但按 F5 / 直接访问 `/cms-mis/users` 是 Tomcat 的 404。
- **根因**：`createWebHistory` 模式下浏览器真的去请求那个路径，而后端只有 Controller，
  没有对应 Handler。主工程 `SpringMvcConfig.addViewControllers` 里逐个列了
  fallback，但**只列到合并那一刻已存在的路由**，`/permissions`、`/depts`、`/approvals`、
  `/export-tasks`、`/search`、`/audit/**` 六条是后加页面，全都不在里面。
- **修复**：把这六行补进 `addViewControllers`，18 条深链实测全部 200。
- **为什么不写 `/**` 一把兜**：那样不存在的 `/api/**` 也会被转发到 index.html，
  前端拿到一段 HTML 却以为是 JSON，报错信息会变得莫名其妙。新增页面必须同步加一行。

### 坑 4：`/categories/status` 要的是 `category:audit` 不是 `manage`

见 §二。这不是 bug，是 B 的权限设计，但它和"建/改/删要 manage"混在一起时极容易写错。
页面按真实注解实现，并用 editor 账号实测确认了 403 的正是这一步。

### 坑 5（真缺陷，已修）：B 的控制台进了 war 但访问 404

- **现象**：`webResources` 声明后，war 里确实有 `console-b/index.html`，
  Tomcat 的 `webapps/cms-mis/console-b/` 下也躺着一整套文件 —— 但浏览器访问全 404。
- **根因**：和坑 1 是同一个病。DispatcherServlet 挂在 `/`，`addResourceHandlers` 只注册了
  `/assets/**`、`/index.html`、`/favicon.ico` 三条；控制台的资源在 `static/**` 下，
  没有对应 Handler，于是"文件在磁盘上，却没人能访问"。
- **修复**：补一条 `/console-b/**` → `/console-b/` 的资源映射。
- **教训**：**"打包进去了"和"能访问"是两件事**。凡是新增一个目录级别的静态资源，
  必须同时在 `addResourceHandlers` 里登记；判据不是"war 里有没有"，而是"curl 得到 200 吗"。

---

## 五、验收实测（本次，2026-12-05）

环境：MySQL 8.0.44 + Tomcat 9.0.124 + JDK 25，war 部署在 `/cms-mis`。

以下几项都写进了脚本，可复跑（幂等、不落库）：

```bash
powershell -NoProfile -ExecutionPolicy Bypass -File tools/verify-merged-all.ps1
# 实测输出：PASS 67 / FAIL 0
```

1. **接口**：admin 登录后打 21 个端点（A 2 个 / B 6 个 / C 8 个 / D 5 个），
   全部 `code=200`；admin 权限集 54 条、`superAdmin=true`。
2. **深链**：18 条路由逐个模拟 F5（带 `<div id="app">` 判定），全部 200 且是应用外壳。
3. **页面 chunk**：17 个页面各自的 `*-<hash>.js` 只有一份、全部 200
   （旧 hash 混入的问题见 §三）。
4. **B 原生控制台**：`/console-b/` 下 8 个静态文件全 200（含 `category.js` 20 KB 那份），
   未登录访问接口是 401 —— 说明它确实靠与 SPA 共用的 Session，而不是自己另起一套鉴权。
5. **适配层**：把 `api.js` 原样加载进 Node 沙箱 + 真 HTTP 打统一后端，
   16 条断言全过（tree/children/subtree/search、标签分页与详情、
   分类审批有待办与历史、`update` 的 id 走路径、`unbind`→`bind` 后文章标签恢复原状）。
6. **权限矩阵**（真实账号，不是推理）：

| 账号 | 角色 | 分类权限 | 读树/读标签 | 改分类（manage） | 提交启停 | 分类审批 | 用户列表 |
|---|---|---|---|---|---|---|---|
| admin | ROLE_ADMIN | view + manage + audit | 200 | 200 | 200 | 200 | 200 |
| editor | ROLE_EDITOR | view + manage | 200 | 200（回 12001 分类不存在） | **403** | **403** | **403** |
| chief | ROLE_CHIEF | view | 200 | **403** | **403** | **403** | **403** |
| author | ROLE_AUTHOR | view | 200 | **403** | **403** | **403** | **403** |

> 探测写操作打的是不存在的 id（999999）：没有权限时切面先回 403，有权限才会进 Service
> 拿到业务错误码。这样既区分得出 200/403，又不会在自检里真的建出一条分类再回头清理。

7. **分类审批闭环**（admin，走的是页面会发出的同一组请求）：
   新建 → `status=1 待审批` → 待审批列表可见 → 通过 → `status=2 已启用` →
   编辑（只写单子）→ 通过 → 名字生效 → 申请停用（changeType=4）→ 通过 → `status=4` →
   删除 → 通过 → 查回 `12001 分类不存在`。
8. **标签闭环**：新建 → 重命名 → 停用 → 给文章打标（用停用标签会被 `12005` 拒，
   文案"标签「x」已停用，不能使用"）→ 清空 → 删除。
9. **中文**：分类名 / 描述用 UTF-8 提交，`查回 name=中文验证分类 desc=中文描述测试`，
   无乱码。

---

## 六、已知限制

1. **分类不支持改父级**：`updateCategory` 明确拒绝 `parentId` 变化（要级联更新整棵子树的
   `level`），页面把"上级分类"做成只读展示。要迁移就新建分类再改文章。
2. **标签的"引用数"是冗余列**：列表显示 `useCount`（缓存列），
   "能不能删"由后端按关联表实时 `COUNT(*)` 判 —— 两者短暂不一致是正常的，以删除结果为准。
3. **批量导入没有文件上传控件**：走"选本地 CSV 读成文本 / 直接粘贴"，
   不占后端上传接口（`POST /users/import` 收的就是纯文本）。
4. **没有图表**：审批中心的统计是数字卡片，没接 ECharts（不为一张图引依赖）。
   D 的 `ReportView` 用的是后端聚合数字 + 进度条，同理。
5. **分页上限 100**：前端 `page-sizes` 只给到 100，与后端 `PageQuery.MAX_SIZE` 对齐 ——
   选了更大的值后端也会截断到 100，显示会骗人。
6. **B 的原生控制台与 SPA 是两套 UI，各管一份数据入口**：
   控制台的样式、菜单、交互都是 B 原来的（原生 DOM，不引 Vue），
   没有跟着 SPA 的路由与主题走；它只是"能打通同一套后端"，不是被重写成 SPA 页面。
   演示时建议只走 SPA，控制台留着对照 B 的原始产出。
7. **控制台的 `article-tag/map` 批量接口没有实现**（统一后端无对应端点）：
   控制台自身视图没用到它，适配层返回空映射。若以后要用，需要后端补一个批量端点。

