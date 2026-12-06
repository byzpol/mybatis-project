# 六表 E-R 与库结构说明

> 适用范围：`cms-memberC`（业务域三｜用户角色权限与授权审批）交付版数据库 `ssm_cms_c`。字段、类型、索引、默认值均逐列核对自 `sql/init.sql`，行数取自脚本末尾的自检输出。

---

## 一、表清单与命名口径

本模块的数据库由 **6 张核心表 + 3 张扩展表** 构成。

| # | 表名 | 类别 | 职责 | 归属 |
|---|---|---|---|---|
| 1 | `sys_user` | 核心 | 用户账号，含 `dept_id`（数据权限依据）与 `status` | 业务域三 |
| 2 | `sys_role` | 核心 | 角色定义，含 `data_scope`（1~5 数据范围） | 业务域三 |
| 3 | `sys_permission` | 核心 | 权限点，`perm_type` 区分菜单 / 按钮 / 接口 | 业务域三 |
| 4 | `sys_user_role` | 核心 | 用户 × 角色关联 | 业务域三 |
| 5 | `sys_role_permission` | 核心 | 角色 × 权限关联 | 业务域三 |
| 6 | `sys_apply_approval` | 核心 | 授权申请审批工单（角色申请 / 权限变更 / 权限回收） | 业务域三 |
| 7 | `sys_dept` | 扩展 | 部门树，支撑数据权限「本部门 / 本部门及以下」 | 业务域三 |
| 8 | `sys_apply_approval_log` | 扩展 | 审批流水，一次动作一条，支撑时间线与回收留痕 | 业务域三 |
| 9 | `sys_oper_log` | 扩展 | 操作日志，`@OperLog` 切面落库，支撑操作审计 | 业务域三（成员D 域的简化版） |

### 1.1 通用字段约定

除两张日志型表外，所有表统一带 6 个公共列（由 `base/BaseEntity` 承载，`AuditMetaObjectHandler` 在 Java 侧填充）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | `BIGINT UNSIGNED` PK AUTO_INCREMENT | 自增主键（不用雪花 ID：19 位长整型超出 JS 安全整数范围，前端会丢精度） |
| `create_by` / `create_time` | `BIGINT UNSIGNED` / `DATETIME` | 创建人 / 创建时间，插入时填充 |
| `update_by` / `update_time` | `BIGINT UNSIGNED` / `DATETIME` | 更新人 / 更新时间，插入与更新都填充 |
| `deleted` | `TINYINT` 默认 0 | 逻辑删除标记，0 未删除 / 1 已删除 |

两张日志表（`sys_apply_approval_log`、`sys_oper_log`）**不继承**该基类：流水是只增不改不删的审计数据，多出 `update_by` / `deleted` 会让人误以为可以改。

---

## 二、六张核心表：字段与索引

### 2.1 `sys_user` 用户表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `username` | VARCHAR(50) | 否 | — | 登录用户名，唯一 |
| `password` | VARCHAR(100) | 否 | — | BCrypt 密文，禁止存明文 |
| `nickname` | VARCHAR(50) | 否 | — | 昵称，界面展示用（不是 real_name） |
| `phone` | VARCHAR(20) | 是 | NULL | 手机号 |
| `email` | VARCHAR(100) | 是 | NULL | 邮箱 |
| `avatar` | VARCHAR(255) | 是 | NULL | 头像 URL |
| `dept_id` | BIGINT UNSIGNED | 是 | NULL | 所属部门，逻辑外键 `sys_dept.id`，数据权限依据 |
| `status` | TINYINT | 否 | 1 | 0 禁用 / 1 正常 |
| `last_login_time` | DATETIME | 是 | NULL | 最后登录时间 |
| `create_by` / `update_by` | BIGINT UNSIGNED | 是 | NULL | 审计列 |
| `create_time` / `update_time` | DATETIME | 否 | CURRENT_TIMESTAMP | 审计列，`update_time` 带 ON UPDATE |
| `deleted` | TINYINT | 否 | 0 | 逻辑删除 |

索引：`PRIMARY KEY (id)`、`UNIQUE KEY uk_username (username, deleted)`、`KEY idx_status (status)`、`KEY idx_user_dept (dept_id)`。

> `uk_username` 带上 `deleted` 末列，是为了让「删除后用同一用户名重新注册」不被唯一索引挡住。

### 2.2 `sys_role` 角色表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `role_code` | VARCHAR(50) | 否 | — | 角色编码，如 `ROLE_ADMIN` |
| `role_name` | VARCHAR(50) | 否 | — | 角色名称 |
| `description` | VARCHAR(255) | 是 | NULL | 描述 |
| `data_scope` | TINYINT | 否 | 5 | 数据范围 1 全部 / 2 自定义 / 3 本部门 / 4 本部门及以下 / 5 仅本人 |
| `sort` | INT | 否 | 0 | 排序号 |
| `status` | TINYINT | 否 | 1 | 0 停用 / 1 启用 |
| 审计四列 + `deleted` | — | — | — | 同上 |

索引：`PRIMARY KEY (id)`、`UNIQUE KEY uk_role_code (role_code, deleted)`、`KEY idx_role_status (status)`。

### 2.3 `sys_permission` 权限表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `permission_code` | VARCHAR(100) | 否 | — | 权限编码，格式 `资源:动作`，如 `system:user:add` |
| `permission_name` | VARCHAR(50) | 否 | — | 权限名称 |
| `perm_type` | TINYINT | 否 | 2 | 1 菜单 / 2 按钮 / 3 接口 |
| `parent_id` | BIGINT UNSIGNED | 否 | 0 | 父级 ID，0 为顶级（自引用，构成菜单树） |
| `path` | VARCHAR(200) | 是 | NULL | 前端路由或接口路径 |
| `http_method` | VARCHAR(10) | 是 | NULL | HTTP 方法（接口类权限有值） |
| `icon` | VARCHAR(50) | 是 | NULL | 菜单图标 |
| `sort` | INT | 否 | 0 | 排序号 |
| `status` | TINYINT | 否 | 1 | 0 停用 / 1 启用 |
| 审计四列 + `deleted` | — | — | — | 同上 |

索引：`PRIMARY KEY (id)`、`UNIQUE KEY uk_permission_code (permission_code, deleted)`、`KEY idx_perm_parent (parent_id)`。

### 2.4 `sys_user_role` 用户角色关联表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `user_id` | BIGINT UNSIGNED | 否 | — | 用户 ID，逻辑外键 `sys_user.id` |
| `role_id` | BIGINT UNSIGNED | 否 | — | 角色 ID，逻辑外键 `sys_role.id` |
| 审计四列 + `deleted` | — | — | — | 同上 |

索引：`PRIMARY KEY (id)`、`UNIQUE KEY uk_user_role (user_id, role_id, deleted)`、`KEY idx_ur_role (role_id)`（反查「该角色下有哪些人」）。

### 2.5 `sys_role_permission` 角色权限关联表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `role_id` | BIGINT UNSIGNED | 否 | — | 角色 ID，逻辑外键 `sys_role.id` |
| `permission_id` | BIGINT UNSIGNED | 否 | — | 权限 ID，逻辑外键 `sys_permission.id` |
| 审计四列 + `deleted` | — | — | — | 同上 |

索引：`PRIMARY KEY (id)`、`UNIQUE KEY uk_role_permission (role_id, permission_id, deleted)`、`KEY idx_rp_perm (permission_id)`（反查「该权限被哪些角色引用」，删除权限点前的校验用）。

### 2.6 `sys_apply_approval` 授权申请审批表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `apply_no` | VARCHAR(32) | 否 | — | 工单号，如 `AP202611100001` |
| `apply_type` | TINYINT | 否 | — | 1 角色申请 / 2 权限变更 / 3 权限回收 |
| `applicant_id` | BIGINT UNSIGNED | 否 | — | 申请人 ID |
| `target_user_id` | BIGINT UNSIGNED | 是 | NULL | 目标用户（角色申请 = 申请人本人；回收 = 被回收人） |
| `target_role_id` | BIGINT UNSIGNED | 是 | NULL | 目标角色 ID |
| `apply_content` | TEXT | 是 | NULL | 申请内容：角色申请 = 角色 ID 列表；权限变更 = 权限 ID 列表（CSV） |
| `before_content` | TEXT | 是 | NULL | 变更前快照（权限变更 / 回收用，便于对比与回溯） |
| `apply_reason` | VARCHAR(500) | 是 | NULL | 申请理由 |
| `status` | TINYINT | 否 | 0 | 0 已申请 / 1 审批中 / 2 已通过 / 3 已驳回 / 4 已撤销 |
| `approver_id` | BIGINT UNSIGNED | 是 | NULL | 审批人 ID |
| `approve_opinion` | VARCHAR(500) | 是 | NULL | 审批意见（驳回必填） |
| `approve_time` | DATETIME | 是 | NULL | 审批时间 |
| 审计四列 + `deleted` | — | — | — | 同上 |

索引：`PRIMARY KEY (id)`、`UNIQUE KEY uk_apply_no (apply_no)`、`KEY idx_apply_applicant (applicant_id)`、`KEY idx_apply_status_time (status, create_time)`、`KEY idx_apply_type (apply_type)`、`KEY idx_apply_target_user (target_user_id)`。

> `uk_apply_no` 是唯一一处**不带** `deleted` 末列的唯一索引，这是刻意的：工单号是对外可引用的业务编号，逻辑删除后也不应被复用，否则历史审批流水会指向含义不同的工单。`idx_apply_status_time` 服务「待审批列表按状态 + 时间排序」这一最高频查询。

---

## 三、关系与外键口径

### 3.1 逻辑外键，不建物理 `FOREIGN KEY`

本项目所有关联列（`sys_user.dept_id`、`sys_user_role.user_id` / `role_id`、`sys_role_permission.role_id` / `permission_id`、`sys_apply_approval.applicant_id` 等）都只做**逻辑外键**：DDL 中不出现任何 `FOREIGN KEY ... REFERENCES` 约束。原因有三条：

1. **便于分库 / 迁移**：物理外键把表绑在同一个库、同一个引擎上。课程环境的建库脚本要能在多台机器、多个 MySQL 实例上直接 `source` 执行，团队主工程 `ssm_cms` 与本模块 `ssm_cms_c` 也需要各自独立重建；带外键的脚本一旦存在跨库引用或导入顺序差异就会失败。
2. **避免级联删除误伤**：`ON DELETE CASCADE` 的语义是「删父连带删子」。在权限系统里，删一个角色若级联删掉 `sys_user_role`，用户会静默失去权限；删一个部门若级联删掉用户，更是灾难。本项目的删除语义必须在 Service 层被显式表达（拒绝删除并给出中文原因），不能交给数据库默认行为。
3. **逻辑删除与外键天然冲突**：所有业务表用 `deleted` 标记删除，行仍在表里。物理外键要么阻止删除（父行不能删）、要么级联删掉子行，两种结果都与「逻辑删除 + 保留审计痕迹」的目标相反。

### 3.2 参照完整性由 Service 层校验承担

放弃物理外键后，引用有效性由 Service 在写库前显式校验，并返回可直接展示给用户的中文提示。主要校验点：

| 校验点 | 位置 | 校验内容 | 错误码 |
|---|---|---|---|
| 分配角色 | `UserServiceImpl.doAssignRoles` | 角色 ID 必须全部存在（数量比对）、且 `status = 1` 启用；否则会出现「授了一个停用角色但看不见权限」的怪状态 | 13005 / 13019 |
| 提交角色申请 | `ApplyServiceImpl.validateRoles` | 同上（存在 + 启用），并额外排除「已拥有的角色」重复申请 | 13005 / 13019 |
| 提交权限变更申请 | `ApplyServiceImpl.fillPermChangeApply` | 目标角色存在、目标权限 ID 全部存在、且不得指向 `ROLE_ADMIN` | 13005 / 13007 / 13010 |
| 提交权限回收申请 | `ApplyServiceImpl.fillPermRecoverApply` | 目标用户存在（`USER_NOT_FOUND`），且其确实持有待回收角色（差集为空则拒绝） | 13001 / 400 |
| 审批生效落库 | `ApplyServiceImpl.applyEffect` | 生效前重新读取目标用户当前持有角色做差集，只插入缺失项（幂等，重复生效不会产生重复行）；若目标用户在此期间被删除，差集为空、不写任何行，但仍写 `EFFECT` 流水，链路可查 | — |
| 用户挂部门 | `UserServiceImpl.create` / `update` | `deptId` 必须存在 | 13015 |
| 删除部门 | `DeptServiceImpl.delete` | 先查子部门（`countChildrenByParentId`）、再查部门下用户（`countUsersByDeptId`） | 13016 / 13017 |
| 删除角色 | `RoleServiceImpl.delete` | 先查持有该角色的用户数（`countByRoleId`） | 13006 |
| 删除权限点 | `PermissionServiceImpl.delete` | 先查子节点数（`countByParentId`）、再查被角色引用数（`countByPermissionId`） | 13020 / 10004 |

这套做法的代价是「校验可能漏写」，因此每个写入路径都必须有对应的单元规则 + 冒烟断言兜底；收益是删除与迁移行为完全可控，且错误提示是面向用户的中文，而不是数据库抛出的 `Cannot delete or update a parent row`。

---

## 四、全库实体关系图

```mermaid
erDiagram
    sys_dept ||--o{ sys_user : "dept_id（逻辑外键）"
    sys_user ||--o{ sys_user_role : "user_id"
    sys_role ||--o{ sys_user_role : "role_id"
    sys_role ||--o{ sys_role_permission : "role_id"
    sys_permission ||--o{ sys_role_permission : "permission_id"
    sys_user ||--o{ sys_apply_approval : "applicant_id / target_user_id"
    sys_role ||--o{ sys_apply_approval : "target_role_id"
    sys_apply_approval ||--o{ sys_apply_approval_log : "apply_id"
    sys_user ||--o{ sys_oper_log : "oper_id"

    sys_user {
        bigint id PK
        varchar username UK
        varchar password
        varchar nickname
        bigint dept_id FK
        tinyint status
        datetime last_login_time
        tinyint deleted
    }
    sys_role {
        bigint id PK
        varchar role_code UK
        varchar role_name
        tinyint data_scope
        tinyint status
        tinyint deleted
    }
    sys_permission {
        bigint id PK
        varchar permission_code UK
        varchar permission_name
        tinyint perm_type
        bigint parent_id
        varchar path
        varchar http_method
        tinyint status
        tinyint deleted
    }
    sys_user_role {
        bigint id PK
        bigint user_id FK
        bigint role_id FK
        tinyint deleted
    }
    sys_role_permission {
        bigint id PK
        bigint role_id FK
        bigint permission_id FK
        tinyint deleted
    }
    sys_apply_approval {
        bigint id PK
        varchar apply_no UK
        tinyint apply_type
        bigint applicant_id FK
        bigint target_user_id FK
        bigint target_role_id FK
        text apply_content
        text before_content
        tinyint status
        bigint approver_id
        varchar approve_opinion
        datetime approve_time
        tinyint deleted
    }
    sys_apply_approval_log {
        bigint id PK
        bigint apply_id FK
        varchar action
        bigint operator_id
        varchar operator_name
        varchar opinion
        datetime create_time
    }
    sys_dept {
        bigint id PK
        bigint parent_id
        varchar ancestors
        varchar dept_name
        int order_num
        tinyint status
        tinyint deleted
    }
    sys_oper_log {
        bigint id PK
        varchar module
        varchar oper_type
        varchar oper_desc
        varchar request_url
        bigint oper_id
        varchar oper_ip
        bigint cost_time
        tinyint status
        datetime oper_time
    }
```

图中 `FK` 标记表示「逻辑外键列」，数据库层面并不存在对应的约束对象。

---

## 五、为什么额外需要 3 张扩展表

任务书界定的「六张核心表」已经能表达 RBAC 主体与一张审批单，但有三个能力无处落地。三张扩展表不是凑数，而是**数据权限与留痕落地的必要条件**：

1. **`sys_dept`：数据权限的载体，不可省。**
   `sys_role.data_scope` 只说「按部门过滤」，但「本部门及以下」需要一棵部门树才能展开。若没有部门表，只有两种退化选择：要么把 `data_scope` 简化成「全部 / 仅本人」两档（则 5 档模型、`DataScopeAspect`、`FIND_IN_SET` 子树查询全部无从谈起），要么把部门名冗余进 `sys_user` 做字符串匹配（无法表达层级，且改部门名即断链）。`sys_dept.ancestors` 祖先串让「本部门及以下」一次 `FIND_IN_SET` 完成，是本项目数据权限演示的技术支点。
2. **`sys_apply_approval_log`：审批留痕的载体，不可省。**
   `sys_apply_approval` 是「当前状态」的表，一行只有最终结果。而「回收留痕」要求回答：谁在什么时候提交、谁领取的、驳回过几次、通过后什么时候生效的。这类过程信息条数是可变的（1~N 条），塞进主表的可变列里必然失控，只能独立成表。它同时是前端审批时间线的唯一数据源，也是答辩时演示「全过程可追溯」的证据。
3. **`sys_oper_log`：操作审计的载体，不可省。**
   工单流水只覆盖审批链路，其余管理操作（新增用户、改角色、重置密码、删权限点）没有任何痕迹。`@OperLog` + `OperLogAspect` 需要一个落库目标，否则「操作留痕」只剩日志文件，重启即散。本表按成员D 域的日志规范简化实现（保留模块、类型、请求、操作人、IP、耗时、结果、失败原因）。

**结论：六表核心 + 3 张扩展。核心表定义 RBAC 与审批的语义，扩展表提供数据权限的层级载体与两类留痕能力；去掉任一扩展表，对应的功能只能以「简化到失真」或「只存在于日志文件」的形式存在。**

---

## 六、三张扩展表：字段与索引

### 6.1 `sys_dept` 部门表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键（种子数据使用 100/101/102/200/201/202 语义化 ID） |
| `parent_id` | BIGINT UNSIGNED | 否 | 0 | 父部门 ID，0 为顶级 |
| `ancestors` | VARCHAR(255) | 否 | '0' | 祖级列表，逗号分隔，如 `0,100,101` |
| `dept_name` | VARCHAR(50) | 否 | — | 部门名称 |
| `order_num` | INT | 否 | 0 | 显示顺序 |
| `leader` | VARCHAR(50) | 是 | NULL | 负责人 |
| `phone` | VARCHAR(20) | 是 | NULL | 联系电话 |
| `email` | VARCHAR(100) | 是 | NULL | 邮箱 |
| `status` | TINYINT | 否 | 1 | 0 停用 / 1 启用 |
| 审计四列 + `deleted` | — | — | — | 同上 |

索引：`PRIMARY KEY (id)`、`KEY idx_dept_parent (parent_id)`（构树）、`KEY idx_dept_ancestors (ancestors)`（子树查询）。

> 同级部门重名由 Service 校验（`DEPT_NAME_DUPLICATE` 13018）而不是唯一索引，因为唯一索引需要 `(parent_id, dept_name, deleted)` 三列组合，而部门允许在停用与启用间反复调整，组合唯一键的维护成本高于收益。

### 6.2 `sys_apply_approval_log` 审批流水表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `apply_id` | BIGINT UNSIGNED | 否 | — | 工单 ID，逻辑外键 `sys_apply_approval.id` |
| `action` | VARCHAR(20) | 否 | — | `SUBMIT` / `CLAIM` / `APPROVE` / `REJECT` / `CANCEL` / `EFFECT` |
| `operator_id` | BIGINT UNSIGNED | 是 | NULL | 操作人 ID |
| `operator_name` | VARCHAR(50) | 是 | NULL | 操作人昵称（冗余存储，避免历史记录随改名而失真） |
| `opinion` | VARCHAR(500) | 是 | NULL | 意见 / 说明 / 生效描述 |
| `create_time` | DATETIME | 否 | CURRENT_TIMESTAMP | 发生时间 |

索引：`PRIMARY KEY (id)`、`KEY idx_aal_apply (apply_id, create_time)`。

本表无 `update_by` / `deleted`：审计流水只追加，结构上就不提供修改与删除的能力。

### 6.3 `sys_oper_log` 操作日志表

| 字段名 | 类型 | 允许空 | 默认值 | 说明 |
|---|---|---|---|---|
| `id` | BIGINT UNSIGNED | 否 | AUTO_INCREMENT | 主键 |
| `module` | VARCHAR(50) | 否 | — | 模块名，如「角色授权」 |
| `oper_type` | VARCHAR(20) | 否 | — | 操作类型枚举名字符串（`CREATE` / `UPDATE` / `DELETE` / `AUDIT` / `OTHER` …） |
| `oper_desc` | VARCHAR(200) | 是 | NULL | 操作描述 |
| `request_method` | VARCHAR(10) | 是 | NULL | HTTP 方法 |
| `request_url` | VARCHAR(500) | 是 | NULL | 请求地址 |
| `oper_id` | BIGINT UNSIGNED | 是 | NULL | 操作人 ID |
| `oper_name` | VARCHAR(50) | 是 | NULL | 操作人昵称 |
| `oper_ip` | VARCHAR(64) | 是 | NULL | 操作 IP |
| `params` | TEXT | 是 | NULL | 请求参数（密码类字段已脱敏，整体截断 2000 字符） |
| `cost_time` | BIGINT | 是 | NULL | 耗时（毫秒） |
| `status` | TINYINT | 否 | 1 | 0 失败 / 1 成功 |
| `error_msg` | VARCHAR(500) | 是 | NULL | 失败原因 |
| `oper_time` | DATETIME | 否 | CURRENT_TIMESTAMP | 操作时间 |

索引：`PRIMARY KEY (id)`、`KEY idx_ol_oper (oper_id, oper_time)`（按人按时间检索）、`KEY idx_ol_module (module)`（按模块检索）。

`oper_type` 存枚举名而非数字：日志表的主要消费者是人（`SELECT * FROM sys_oper_log` 直接看），存 `AUDIT` 比存 `5` 自解释；代价是该列一旦入库即为持久化契约，枚举名不允许改。

---

## 六表之外的扩展表：sys_login_log（登录审计）

| 列 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT | 主键 |
| `username` | VARCHAR(50) | 登录名（**失败时也记录**，撞库就靠它查） |
| `user_id` | BIGINT NULL | 用户ID（用户名不存在时为空） |
| `login_ip` | VARCHAR(64) | 登录IP |
| `user_agent` | VARCHAR(255) | UA（截断 255） |
| `login_status` | TINYINT | 1=成功 2=失败 |
| `message` | VARCHAR(200) | 说明（密码错误/账号锁定/账号禁用/登录成功…） |
| `login_time` | DATETIME | 发生时间 |

索引：`idx_ll_username(username, login_time)`、`idx_ll_status(login_status)`、`idx_ll_time(login_time)`。

**为什么单独一张表**：`sys_oper_log` 记录"登录之后做了什么"，需要有操作人上下文；
认证过程本身（尤其是失败）没有操作人上下文，且要按"结果/用户名/时间"独立筛选。
混在一起会导致"失败的登录"没有可筛字段。

**为什么没有 deleted**：这是只追加的审计表，登录历史不应被逻辑删除。


## 六表之外的扩展表：sys_export_task（异步导出任务）

| 列 | 类型 | 说明 |
|---|---|---|
| `task_no` | VARCHAR(32) | 任务号（唯一），对外只暴露它 |
| `task_type` | TINYINT | 1=用户导出 2=操作日志导出 |
| `task_name` / `params_json` | VARCHAR | 展示名 + 筛选条件快照（JSON，出问题可复现） |
| `status` | TINYINT | 0=排队 1=执行中 2=成功 3=失败 4=已过期 |
| `progress` / `total_rows` | INT | 进度 0~100 / 总行数（按已写行数推进） |
| `file_name` / `file_path` / `file_size` | VARCHAR/BIGINT | 文件三要素；**`file_path` 绝不返回前端** |
| `requester_id` / `requester_name` | BIGINT/VARCHAR | 发起人（下载与列表都按它做归属校验） |
| `expire_time` | DATETIME | 文件过期时间，到期由清理任务删文件并置"已过期" |

索引：`uk_export_task_no(task_no)`、`idx_export_requester(requester_id, create_time)`、
`idx_export_status(status)`、`idx_export_expire(expire_time)`。

**为什么文件不存数据库**：CSV 放 BLOB 会把库撑大、备份变慢、读时还占缓存。
落磁盘 + 任务表记路径与过期时间，是更常见的做法（对象存储是它的升级版）。

**为什么"已过期"要保留任务行**：审计要能回答"某人在某时导出过什么"，
文件是易耗品、记录不是。


## 七、关键设计说明

### 7.1 关联表用物理删除

`sys_user_role` / `sys_role_permission` 的写入语义是「全量覆盖」：先删旧关系，再批量插入新关系（`deleteByUserId` / `deleteByRoleId` + `insertBatch`，同一事务内）。这里的删除是**物理 DELETE**，不是逻辑删除。

原因很直接：逻辑删除会撞唯一键。`uk_user_role (user_id, role_id, deleted)` 的 `deleted` 是 0/1 两值域，同一对 `(user_id, role_id)` 被「删 → 授权 → 再删 → 再授权」两轮后，就会出现两条 `deleted=1` 的历史行，第三轮插入再次撞键失败。要绕开只能把 `deleted` 改成时间戳或 UUID，那等于放弃「0/1 逻辑删除」这套全库统一的约定。

关联表不承载业务含义与审计价值，历史关系的变化不需要「可回滚」，审批流水（`sys_apply_approval_log`）已经记录了每次授权 / 回收的动作与操作人。因此这里物理删除是正确取舍：语义干净、唯一键稳定、写入幂等。

### 7.2 `ancestors` 存祖先串

若只存 `parent_id`，查「本部门及以下」必须递归：先查子部门，再查子部门的子部门……N 次往返，且树深变化时无从优化。存一份 `0,100,101` 的祖先串后，一次查询即可：

```sql
SELECT id FROM sys_dept
 WHERE deleted = 0 AND (id = #{deptId} OR FIND_IN_SET(#{deptId}, ancestors));
```

代价是部门移动时必须级联维护子孙的祖先串——`DeptServiceImpl` 用 `updateDescendantsAncestors` 把子孙 `ancestors` 中「以 oldPath 开头的片段」替换成 newPath；必须用 `CHAR_LENGTH` + `SUBSTRING` 精确截断，不能用 `REPLACE`（可能误伤串中间的相同片段）。

### 7.3 `apply_content` 存 CSV 片段

三类工单的「内容」分别是角色 ID 列表、权限 ID 列表。本项目把它存成一段 CSV 文本（如 `96,97,98`），而不是建第七张「工单明细表」。

理由：内容只被整体读写，从不按单个 ID 检索或聚合；一张明细表会带来「工单表 + 明细表」两次写入、双份一致性校验，以及为了三类不同语义再拆三张表或加类型列的复杂度。CSV 的代价是没有引用完整性——解析时非法 ID 会被跳过并记 WARN（`parseIds`），有效 ID 在提交阶段已由 Service 校验存在性，因此写入侧的可信度由提交校验保证。变更前后对比用 `before_content` 同样以 CSV 存快照，审批面板可以直接做差集展示。

### 7.4 时间字段统一 `DATETIME`

全库时间列统一 `DATETIME`（不用 `TIMESTAMP`、不用 `DATE`）：

- `TIMESTAMP` 受 `time_zone` 影响，跨环境（本机 / 答辩机 / 服务器）导出的数据可能整体偏移；`DATETIME` 存字面值，行为可预期。
- 秒级精度足够：工单流水按 `create_time` 排序不依赖微秒；不引 `DATETIME(3)` 也省掉 Java 侧 `LocalDateTime` 精度对齐的麻烦。
- 只有 `DATETIME` 才能写 `DEFAULT CURRENT_TIMESTAMP` / `ON UPDATE CURRENT_TIMESTAMP` 而不引起时区争议；本项目的约定是「以 MyBatis-Plus 的 `AuditMetaObjectHandler` 在 Java 侧填充为准（能拿到当前用户 ID），数据库 DEFAULT 只作为绕过 ORM 直接 insert 时的兜底」。
- 时间字段全部映射到 Java 的 `LocalDateTime`（不是 `Date`），避免 `java.util.Date` 的时区与可变性问题。

---

### 6.x 临时授权的有效期字段（P1 增补）

`sys_user_role` 增加了三列，用来表达"限时授权"：

| 列 | 类型 | 说明 |
|---|---|---|
| `start_time` | DATETIME NULL | 生效时间；为空 = 立即生效 |
| `end_time` | DATETIME NULL | 到期时间；**为空 = 永久**（普通角色授权） |
| `apply_id` | BIGINT UNSIGNED NULL | 来源工单；到期回收时凭它回写工单时间线 |

配套索引 `idx_ur_end_time(end_time)`：到期扫描 `WHERE end_time IS NOT NULL AND end_time <= now`
只走这条索引，扫描成本与授权总量无关（而非全表扫）。

`sys_apply_approval` 增加 `effect_start_time` / `effect_end_time`：工单上记录"这批授权的窗口"，
审批通过时按它落库；也让审批页面能直接显示"这条授权从什么时候到什么时候"。

> 为什么把有效期放在 `sys_user_role` 而不是新建一张 `sys_temporary_grant` 表：
> 临时授权与永久授权在**读取路径上完全一样**（都是"用户有哪些角色"），
> 拆表会让每条权限查询都要 UNION 一次。用可空列表达"永久/限时"，读取零成本，
> 代价是删除时要区分"到期回收"与"管理员回收"两种留痕方式 —— 这两者在工单与日志里已经能区分。
### 7.x 逻辑删除与唯一索引的冲突（实测踩到，必须知道）

唯一索引都把 `deleted` 放在末列（`uk_username(username, deleted)` 等），目的是"删除后可以用同名重建"。
但它只能容纳**一条**已删除记录：`建 → 删 → 再建同名 → 再删` 时，第二条 `deleted=1` 会撞唯一键（MySQL 1062）。

本工程的解法是**墓碑重命名**：逻辑删除时同时把业务键改成 `原名 + _del_ + id`，
这样任意多轮的"建-删"都不会冲突。已在三处落地：
`UserServiceImpl#delete`（用户名）、`RoleServiceImpl#delete`（角色编码）、`PermissionServiceImpl#delete`（权限编码）。

> 这个缺陷不是设计时想到的，是压测脚本连续跑两轮时抓出来的：第二轮删除全部失败、账号残留。
> 更彻底的方案是把 `deleted` 改成可空的 `deleted_at` 时间戳（MySQL 唯一索引允许多个 NULL），
> 但那需要改全库所有表与 MP 的逻辑删除配置，课程范围内选择墓碑方案。
## 八、建表顺序与执行方式

### 8.1 执行顺序

逻辑外键意味着建表顺序**不被数据库强制**，但数据插入顺序有依赖（先部门后用户、先角色 / 权限后关联表）。实际顺序如下：

```mermaid
graph LR
    A["DROP / CREATE DATABASE<br/>ssm_cms_c（utf8mb4）"] --> B["USE ssm_cms_c"]
    B --> C["建表 1: sys_user"]
    C --> D["建表 2: sys_role"]
    D --> E["建表 3: sys_permission"]
    E --> F["建表 4-5: sys_user_role<br/>sys_role_permission"]
    F --> G["建表 6: sys_apply_approval"]
    G --> H["建表 7-9: sys_dept<br/>sys_apply_approval_log<br/>sys_oper_log"]
    H --> I["种子 1: sys_dept（6 条，先于 sys_user）"]
    I --> J["种子 2: sys_role（6 条）"]
    J --> K["种子 3: sys_permission（66 条）"]
    K --> L["种子 4: sys_user（6 条）"]
    L --> M["种子 5-6: sys_user_role（6 条）<br/>sys_role_permission（137 条）"]
    M --> N["种子 7-8: sys_apply_approval（3 条）<br/>sys_apply_approval_log（7 条）"]
    N --> O["自检 SELECT：9 张表行数"]
```

注意三处顺序依赖，顺序错了会得到「数量正确但内容是错」的数据：

1. `sys_dept` 必须先于 `sys_user`：种子用户的 `dept_id` 指向 100/101/102/200/202。
2. `sys_role` / `sys_permission` 必须先于两张关联表；其中超管的 66 条授权由 `INSERT INTO sys_role_permission SELECT 1, id FROM sys_permission` 生成，必须排在 `sys_permission` 种子之后。
3. `sys_apply_approval` 必须先于 `sys_apply_approval_log`（`apply_id` 取自增 ID 1/2/3），且工单 3 的审批信息由后续 `UPDATE` 补写。

### 8.2 执行方式

```powershell
mysql -u root -p --default-character-set=utf8mb4 -e "source sql/init.sql"
```

- `--default-character-set=utf8mb4` 必须显式指定：Windows 控制台默认代码页不是 UTF-8，漏掉这一项会把脚本里的中文注释与部门名、角色名导成乱码（表现为「登录成功但界面全是问号」）。
- 脚本开头即 `DROP DATABASE IF EXISTS ssm_cms_c; CREATE DATABASE ...`，可反复执行；库名独立于团队主库 `ssm_cms`，互不影响。
- 脚本可重复执行，但每次都会重建库，因此**不要**在已录入演示数据的库上重跑。

### 8.3 脚本自检输出

脚本末尾的 `SELECT ... UNION ALL ...` 会打印 9 张表的行数，用于「导入是否成功」的一眼确认：

| 表名 | 期望行数 | 含义 |
|---|---|---|
| `sys_dept` | 6 | 内容中心(100/101/102) + 技术中心(200/201/202) 两棵树 |
| `sys_user` | 6 | admin / chief / editor / auditor / author / viewer |
| `sys_role` | 6 | 超管 / 主编 / 编辑 / 审核员 / 投稿人 / 只读访客 |
| `sys_permission` | 66 | 菜单 12 + 按钮 50 + 接口 4 |
| `sys_user_role` | 6 | 一人一角色 |
| `sys_role_permission` | 137 | 超管 66（SELECT 生成）+ 其余 71（显式 VALUES） |
| `sys_apply_approval` | 3 | 待审批 1 / 审批中 1 / 已通过 1 |
| `sys_apply_approval_log` | 7 | 工单 1 提交；工单 2 提交 + 领取；工单 3 提交 + 领取 + 通过 + 生效 |
| `sys_oper_log` | 0 | 操作日志由运行期 `@OperLog` 切面写入，种子数据不预置 |

任一数字与表中不符，即为导入不完整或脚本被截断，应先重导再验证接口。
