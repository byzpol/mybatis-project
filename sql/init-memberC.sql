-- ============================================================================
--  业务域三｜用户角色权限与授权审批（成员C） 建库脚本
--  库名：ssm_cms_c（独立演示库，不影响团队主库 ssm_cms）
--  执行：mysql -u root -p --default-character-set=utf8mb4 -e "source sql/init.sql"
--
--  表清单
--    六张核心表（任务书指定，本域主责）
--      sys_user / sys_role / sys_permission / sys_user_role / sys_role_permission
--      sys_apply_approval
--    三张扩展表（为了让「数据权限」与「审批留痕」真正可落地，见 docs/六表E-R.md §五）
--      sys_dept                 部门树，数据权限（本部门/本部门及以下）的载体
--      sys_apply_approval_log   审批流水，一次审批动作一条，支撑时间线与留痕
--      sys_oper_log             操作日志，@OperLog 切面落库，支撑审计
--
--  设计约定（与团队主工程 cms-mis 一致）
--    · 主键：BIGINT UNSIGNED AUTO_INCREMENT
--    · 审计：create_by / create_time / update_by / update_time
--    · 逻辑删除：deleted（0 未删除 / 1 已删除），唯一索引都带上 deleted 末列
--    · 状态：status（0 停用/禁用，1 启用/正常）
-- ============================================================================

DROP DATABASE IF EXISTS `ssm_cms_c`;
CREATE DATABASE `ssm_cms_c` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE `ssm_cms_c`;

-- ============================================================================
--  一、六张核心表
-- ============================================================================

-- ---------------------------------------------------------------------------
-- sys_user 用户表
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_user` (
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `username`        VARCHAR(50)     NOT NULL                COMMENT '登录用户名，唯一',
    `password`        VARCHAR(100)    NOT NULL                COMMENT '密码（BCrypt 密文，禁止存明文）',
    `nickname`        VARCHAR(50)     NOT NULL                COMMENT '昵称，界面展示用',
    `phone`           VARCHAR(20)     NULL     DEFAULT NULL   COMMENT '手机号',
    `email`           VARCHAR(100)    NULL     DEFAULT NULL   COMMENT '邮箱',
    `avatar`          VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '头像URL',
    `dept_id`         BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '所属部门ID（逻辑外键 sys_dept.id，数据权限依据）',
    `status`          TINYINT         NOT NULL DEFAULT 1      COMMENT '账号状态：0=禁用 1=正常',
    `last_login_time` DATETIME        NULL     DEFAULT NULL   COMMENT '最后登录时间',
    `create_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`, `deleted`),
    KEY `idx_status` (`status`),
    KEY `idx_user_dept` (`dept_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '用户表';

-- ---------------------------------------------------------------------------
-- sys_role 角色表
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_role` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `role_code`   VARCHAR(50)     NOT NULL                COMMENT '角色编码，如 ROLE_ADMIN',
    `role_name`   VARCHAR(50)     NOT NULL                COMMENT '角色名称',
    `description` VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '角色描述',
    `data_scope`  TINYINT         NOT NULL DEFAULT 5      COMMENT '数据权限：1=全部 2=自定义 3=本部门 4=本部门及以下 5=仅本人',
    `sort`        INT             NOT NULL DEFAULT 0      COMMENT '排序号',
    `status`      TINYINT         NOT NULL DEFAULT 1      COMMENT '状态：0=停用 1=启用',
    `create_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_role_code` (`role_code`, `deleted`),
    KEY `idx_role_status` (`status`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '角色表';

-- ---------------------------------------------------------------------------
-- sys_permission 权限表（三级：菜单 / 按钮 / 接口）
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_permission` (
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `permission_code` VARCHAR(100)    NOT NULL                COMMENT '权限编码，格式 资源:动作，如 system:user:add',
    `permission_name` VARCHAR(50)     NOT NULL                COMMENT '权限名称',
    `perm_type`       TINYINT         NOT NULL DEFAULT 2      COMMENT '类型：1=菜单 2=按钮 3=接口',
    `parent_id`       BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '父级ID，0=顶级',
    `path`            VARCHAR(200)    NULL     DEFAULT NULL   COMMENT '前端路由或接口路径',
    `http_method`     VARCHAR(10)     NULL     DEFAULT NULL   COMMENT 'HTTP方法（接口类权限有值）',
    `icon`            VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '菜单图标（前端用）',
    `sort`            INT             NOT NULL DEFAULT 0      COMMENT '排序号',
    `status`          TINYINT         NOT NULL DEFAULT 1      COMMENT '状态：0=停用 1=启用',
    `create_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_permission_code` (`permission_code`, `deleted`),
    KEY `idx_perm_parent` (`parent_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '权限表';

-- ---------------------------------------------------------------------------
-- sys_user_role 用户角色关联表（联合唯一索引）
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_user_role` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '用户ID（逻辑外键 sys_user.id）',
    `role_id`     BIGINT UNSIGNED NOT NULL                COMMENT '角色ID（逻辑外键 sys_role.id）',
    `start_time`  DATETIME        NULL     DEFAULT NULL   COMMENT '授权生效时间（NULL=立即生效）',
    `end_time`    DATETIME        NULL     DEFAULT NULL   COMMENT '授权到期时间（NULL=永久；到期由定时任务回收）',
    `apply_id`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '来源工单ID（临时授权审批通过后写入，用于到期留痕）',
    `create_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_role` (`user_id`, `role_id`, `deleted`),
    KEY `idx_ur_role` (`role_id`),
    KEY `idx_ur_end_time` (`end_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '用户角色关联表';

-- ---------------------------------------------------------------------------
-- sys_role_permission 角色权限关联表（联合唯一索引）
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_role_permission` (
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `role_id`       BIGINT UNSIGNED NOT NULL                COMMENT '角色ID（逻辑外键 sys_role.id）',
    `permission_id` BIGINT UNSIGNED NOT NULL                COMMENT '权限ID（逻辑外键 sys_permission.id）',
    `create_by`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_role_permission` (`role_id`, `permission_id`, `deleted`),
    KEY `idx_rp_perm` (`permission_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '角色权限关联表';

-- ---------------------------------------------------------------------------
-- sys_apply_approval 授权申请审批表（角色申请 / 权限变更 / 权限回收）
--   状态机：0 已申请(待审批) → 1 审批中(已领取) → 2 已通过 / 3 已驳回
--           0 → 4 已撤销（申请人自己撤回）；2 之后回收走"权限回收"新工单
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_apply_approval` (
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `apply_no`        VARCHAR(32)     NOT NULL                COMMENT '工单号，如 AP202611100001',
    `apply_type`      TINYINT         NOT NULL                COMMENT '类型：1=角色申请 2=权限变更 3=权限回收',
    `applicant_id`    BIGINT UNSIGNED NOT NULL                COMMENT '申请人ID',
    `target_user_id`  BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '目标用户ID（角色申请=申请人本人；回收=被回收人）',
    `target_role_id`  BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '目标角色ID',
    `apply_content`   TEXT            NULL                    COMMENT '申请内容：角色申请=角色ID列表；权限变更=权限ID列表',
    `before_content`  TEXT            NULL                    COMMENT '变更前快照（权限变更/回收用，便于对比与回滚）',
    `apply_reason`    VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '申请理由',
    `status`          TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0=已申请 1=审批中 2=已通过 3=已驳回 4=已撤销',
    `approver_id`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '审批人ID',
    `approve_opinion` VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '审批意见（驳回必填）',
    `approve_time`    DATETIME        NULL     DEFAULT NULL   COMMENT '审批时间',
    `effect_start_time` DATETIME      NULL     DEFAULT NULL   COMMENT '生效起始（临时授权用）',
    `effect_end_time`   DATETIME      NULL     DEFAULT NULL   COMMENT '生效截止（临时授权用，到期自动回收）',
    `version`          INT           NOT NULL DEFAULT 0      COMMENT '乐观锁版本号（并发审批保护，MP @Version）',
    `create_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_apply_no` (`apply_no`),
    KEY `idx_apply_applicant` (`applicant_id`),
    KEY `idx_apply_status_time` (`status`, `create_time`),
    KEY `idx_apply_type` (`apply_type`),
    KEY `idx_apply_target_user` (`target_user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '授权申请审批表';

-- ============================================================================
--  二、三张扩展表
-- ============================================================================

-- ---------------------------------------------------------------------------
-- sys_dept 部门表（树形，数据权限的基础）
--   ancestors 存 "0,100,101" 形式，配合 FIND_IN_SET 一次查出整棵子树
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_dept` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `parent_id`   BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '父部门ID，0=顶级',
    `ancestors`   VARCHAR(255)    NOT NULL DEFAULT '0'    COMMENT '祖级列表，逗号分隔，如 0,100,101',
    `dept_name`   VARCHAR(50)     NOT NULL                COMMENT '部门名称',
    `order_num`   INT             NOT NULL DEFAULT 0      COMMENT '显示顺序',
    `leader`      VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '负责人',
    `phone`       VARCHAR(20)     NULL     DEFAULT NULL   COMMENT '联系电话',
    `email`       VARCHAR(100)    NULL     DEFAULT NULL   COMMENT '邮箱',
    `status`      TINYINT         NOT NULL DEFAULT 1      COMMENT '状态：0=停用 1=启用',
    `create_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    KEY `idx_dept_parent` (`parent_id`),
    KEY `idx_dept_ancestors` (`ancestors`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '部门表';

-- ---------------------------------------------------------------------------
-- sys_apply_approval_log 审批流水表（一次动作一条，构成审批时间线）
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_apply_approval_log` (
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `apply_id`      BIGINT UNSIGNED NOT NULL                COMMENT '工单ID（逻辑外键 sys_apply_approval.id）',
    `action`        VARCHAR(20)     NOT NULL                COMMENT '动作：SUBMIT/CLAIM/APPROVE/REJECT/CANCEL/EFFECT',
    `operator_id`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '操作人ID',
    `operator_name` VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '操作人昵称（冗余，避免查历史时名字已改）',
    `opinion`       VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '意见/说明',
    `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    PRIMARY KEY (`id`),
    KEY `idx_aal_apply` (`apply_id`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '审批流水表';

-- ---------------------------------------------------------------------------
-- sys_oper_log 操作日志表（@OperLog 切面写入，演示"操作留痕"）
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_oper_log` (
    `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `module`         VARCHAR(50)     NOT NULL                COMMENT '模块名，如"角色授权"',
    `oper_type`      VARCHAR(20)     NOT NULL                COMMENT '操作类型：INSERT/UPDATE/DELETE/AUDIT/GRANT/OTHER',
    `oper_desc`      VARCHAR(200)    NULL     DEFAULT NULL   COMMENT '操作描述',
    `request_method` VARCHAR(10)     NULL     DEFAULT NULL   COMMENT 'HTTP 方法',
    `request_url`    VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '请求地址',
    `oper_id`        BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '操作人ID',
    `oper_name`      VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '操作人昵称',
    `oper_ip`        VARCHAR(64)     NULL     DEFAULT NULL   COMMENT '操作IP',
    `params`         TEXT            NULL                    COMMENT '请求参数（脱敏后，最长 2000 字符）',
    `cost_time`      BIGINT          NULL     DEFAULT NULL   COMMENT '耗时（毫秒）',
    `status`         TINYINT         NOT NULL DEFAULT 1      COMMENT '结果：0=失败 1=成功',
    `error_msg`      VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '失败原因',
    `oper_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (`id`),
    KEY `idx_ol_oper` (`oper_id`, `oper_time`),
    KEY `idx_ol_module` (`module`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '操作日志表';

-- ---------------------------------------------------------------------------
-- sys_login_log 登录日志表（认证审计：成功/失败、IP、UA、失败原因）
--   与"登录失败锁定"配套：等保要求登录成功与失败都要留记录，且可查询
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_login_log` (
    `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `username`     VARCHAR(50)     NOT NULL                COMMENT '登录名（失败时也记，用于排查撞库）',
    `user_id`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '用户ID（用户名不存在时为空）',
    `login_ip`     VARCHAR(64)     NULL     DEFAULT NULL   COMMENT '登录IP',
    `user_agent`   VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '浏览器/客户端标识（截断 255）',
    `login_status` TINYINT         NOT NULL DEFAULT 1      COMMENT '结果：0=失败 1=成功',
    `message`      VARCHAR(200)    NULL     DEFAULT NULL   COMMENT '说明：登录成功 / 密码错误 / 账号锁定 / 账号禁用 …',
    `login_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    PRIMARY KEY (`id`),
    KEY `idx_ll_username` (`username`, `login_time`),
    KEY `idx_ll_status` (`login_status`),
    KEY `idx_ll_time` (`login_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '登录日志表';

-- ---------------------------------------------------------------------------
-- sys_export_task 异步导出任务表
--   大导出不让前端干等：提交任务 → 后台线程分段写文件 → 前端轮询进度 → 下载
--   状态机：0 排队 → 1 执行中 → 2 成功 / 3 失败；成功/失败后到期 → 4 已过期
-- ---------------------------------------------------------------------------
CREATE TABLE `sys_export_task` (
    `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_no`        VARCHAR(32)     NOT NULL                COMMENT '任务号，如 EX20261124153000A1B2',
    `task_type`      TINYINT         NOT NULL                COMMENT '类型：1=用户导出 2=操作日志导出',
    `task_name`      VARCHAR(100)    NOT NULL                COMMENT '任务名称（列表展示）',
    `params_json`    VARCHAR(1000)   NULL     DEFAULT NULL   COMMENT '筛选条件快照（JSON）',
    `status`         TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0=排队 1=执行中 2=成功 3=失败 4=已过期',
    `progress`       INT             NOT NULL DEFAULT 0      COMMENT '进度 0~100',
    `total_rows`     INT             NULL     DEFAULT NULL   COMMENT '导出总行数（执行中逐步逼近）',
    `file_name`      VARCHAR(200)    NULL     DEFAULT NULL   COMMENT '文件名',
    `file_path`      VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '文件绝对路径（服务端内部使用）',
    `file_size`      BIGINT          NULL     DEFAULT NULL   COMMENT '文件字节数',
    `error_msg`      VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '失败原因',
    `requester_id`   BIGINT UNSIGNED NOT NULL                COMMENT '发起人ID',
    `requester_name` VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '发起人昵称（冗余，便于列表展示）',
    `start_time`     DATETIME        NULL     DEFAULT NULL   COMMENT '开始执行时间',
    `end_time`       DATETIME        NULL     DEFAULT NULL   COMMENT '结束时间',
    `expire_time`    DATETIME        NULL     DEFAULT NULL   COMMENT '文件过期时间（到期后清理任务删除文件）',
    `create_by`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`        TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_export_task_no` (`task_no`),
    KEY `idx_export_requester` (`requester_id`, `create_time`),
    KEY `idx_export_status` (`status`),
    KEY `idx_export_expire` (`expire_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '异步导出任务表';

-- ============================================================================
--  三、演示数据
--  统一口令：123456（BCrypt 密文，$2a$10$ 前缀，可通过 BCryptPasswordEncoder.matches 校验）
-- ============================================================================

-- ---- 部门（两棵树：内容中心 / 技术中心）----
INSERT INTO `sys_dept` (`id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `status`) VALUES
 (100, 0,   '0',        '内容中心',   1, '王主编', 1),
 (101, 100, '0,100',    '编辑部',     1, '李编辑', 1),
 (102, 100, '0,100',    '审核组',     2, '张审核', 1),
 (200, 0,   '0',        '技术中心',   2, '系统管理员', 1),
 (201, 200, '0,200',    '平台研发部', 1, '陈研发', 1),
 (202, 200, '0,200',    '运维部',     2, '赵运维', 1);

-- ---- 角色 ----
INSERT INTO `sys_role` (`id`, `role_code`, `role_name`, `description`, `data_scope`, `sort`, `status`) VALUES
 (1, 'ROLE_ADMIN',   '超级管理员', '全部权限，绕过权限校验（兜底分支）',       1, 1, 1),
 (2, 'ROLE_CHIEF',   '主编',       '内容终审、发布下架、本部门及以下数据',     4, 2, 1),
 (3, 'ROLE_EDITOR',  '编辑',       '内容初审、分类维护、本部门数据',           3, 3, 1),
 (4, 'ROLE_AUDITOR', '审核员',     '只做内容审核，本部门数据',                 3, 4, 1),
 (5, 'ROLE_AUTHOR',  '投稿人',     '只能创建/编辑/提交自己的内容',             5, 5, 1),
 (6, 'ROLE_VIEWER',  '只读访客',   '只读，仅本人数据，用于演示越权拦截',       5, 6, 1);

-- ---- 权限：1) 菜单（perm_type=1）----
INSERT INTO `sys_permission` (`id`, `permission_code`, `permission_name`, `perm_type`, `parent_id`, `path`, `icon`, `sort`, `status`) VALUES
 (1,  'system:menu',          '系统管理',   1, 0,   '/system',           'setting',  1, 1),
 (2,  'system:user:menu',     '用户管理',   1, 1,   '/system/user',      'user',     1, 1),
 (3,  'system:role:menu',     '角色管理',   1, 1,   '/system/role',      'peoples',  2, 1),
 (4,  'system:perm:menu',     '权限管理',   1, 1,   '/system/permission','tree',     3, 1),
 (5,  'system:dept:menu',     '部门管理',   1, 1,   '/system/dept',      'tree-table',4, 1),
 (6,  'system:apply:menu',    '审批中心',   1, 1,   '/system/apply',     'mdi:check-decagram', 5, 1),
 (7,  'system:log:menu',      '操作日志',   1, 1,   '/system/oper-log',  'form',     6, 1),
 (8,  'content:menu',         '内容管理',   1, 0,   '/content',          'documentation', 2, 1),
 (9,  'article:menu',         '文章管理',   1, 8,   '/content/article',  'edit',     1, 1),
 (10, 'category:menu',        '分类管理',   1, 8,   '/content/category', 'list',     2, 1),
 (11, 'tag:menu',             '标签管理',   1, 8,   '/content/tag',      'tag',      3, 1),
 (12, 'report:menu',          '统计报表',   1, 8,   '/content/report',   'chart',    4, 1);

-- ---- 权限：2) 按钮/功能点（perm_type=2）与接口（perm_type=3）----
INSERT INTO `sys_permission` (`id`, `permission_code`, `permission_name`, `perm_type`, `parent_id`, `path`, `http_method`, `sort`, `status`) VALUES
 -- 用户管理（成员C）
 (20, 'system:user:list',       '用户查询',   2, 2, '/api/v1/users',               'GET',    1, 1),
 (21, 'system:user:add',        '用户新增',   2, 2, '/api/v1/users',               'POST',   2, 1),
 (22, 'system:user:edit',       '用户修改',   2, 2, '/api/v1/users/{id}',          'PUT',    3, 1),
 (23, 'system:user:delete',     '用户删除',   2, 2, '/api/v1/users/{id}',          'DELETE', 4, 1),
 (24, 'system:user:status',     '用户启停',   2, 2, '/api/v1/users/{id}/status',   'PUT',    5, 1),
 (25, 'system:user:resetPwd',   '重置密码',   2, 2, '/api/v1/users/{id}/password', 'PUT',    6, 1),
 (26, 'system:user:assignRole', '分配角色',   2, 2, '/api/v1/users/{id}/roles',    'PUT',    7, 1),
 (27, 'system:user:export',     '用户导出',   3, 2, '/api/v1/users/export',        'GET',    8, 1),
 -- 角色管理（成员C）
 (30, 'system:role:list',       '角色查询',   2, 3, '/api/v1/roles',               'GET',    1, 1),
 (31, 'system:role:add',        '角色新增',   2, 3, '/api/v1/roles',               'POST',   2, 1),
 (32, 'system:role:edit',       '角色修改',   2, 3, '/api/v1/roles/{id}',          'PUT',    3, 1),
 (33, 'system:role:delete',     '角色删除',   2, 3, '/api/v1/roles/{id}',          'DELETE', 4, 1),
 (34, 'system:role:status',     '角色启停',   2, 3, '/api/v1/roles/{id}/status',   'PUT',    5, 1),
 (35, 'system:role:grant',      '角色授权',   2, 3, '/api/v1/roles/{id}/permissions','PUT',  6, 1),
 (36, 'system:role:dataScope',  '数据范围',   2, 3, '/api/v1/roles/{id}/data-scope','PUT',   7, 1),
 -- 权限管理（成员C）
 (40, 'system:perm:list',       '权限查询',   2, 4, '/api/v1/permissions',         'GET',    1, 1),
 (41, 'system:perm:add',        '权限新增',   2, 4, '/api/v1/permissions',         'POST',   2, 1),
 (42, 'system:perm:edit',       '权限修改',   2, 4, '/api/v1/permissions/{id}',    'PUT',    3, 1),
 (43, 'system:perm:delete',     '权限删除',   2, 4, '/api/v1/permissions/{id}',    'DELETE', 4, 1),
 -- 部门管理（成员C）
 (50, 'system:dept:list',       '部门查询',   2, 5, '/api/v1/depts',               'GET',    1, 1),
 (51, 'system:dept:add',        '部门新增',   2, 5, '/api/v1/depts',               'POST',   2, 1),
 (52, 'system:dept:edit',       '部门修改',   2, 5, '/api/v1/depts/{id}',          'PUT',    3, 1),
 (53, 'system:dept:delete',     '部门删除',   2, 5, '/api/v1/depts/{id}',          'DELETE', 4, 1),
 -- 审批中心（成员C）
 (60, 'system:apply:list',      '工单查询',   2, 6, '/api/v1/applies',             'GET',    1, 1),
 (61, 'system:apply:submit',    '提交申请',   2, 6, '/api/v1/applies',             'POST',   2, 1),
 (62, 'system:apply:audit',     '审批工单',   2, 6, '/api/v1/applies/{id}/audit',  'PUT',    3, 1),
 (63, 'system:apply:claim',     '领取工单',   2, 6, '/api/v1/applies/{id}/claim',  'PUT',    4, 1),
 (64, 'system:apply:cancel',    '撤销申请',   2, 6, '/api/v1/applies/{id}/cancel', 'PUT',    5, 1),
 (65, 'system:apply:recover',   '申请回收',   2, 6, '/api/v1/applies/recover',     'POST',   6, 1),
 (66, 'system:apply:stats',     '审批看板',   2, 6, '/api/v1/applies/stats',       'GET',    7, 1),
 -- 日志与系统（成员D / 公共）
 (70, 'system:log:list',        '操作日志查询', 2, 7, '/api/v1/system/oper-logs',    'GET',  1, 1),
 (71, 'system:cache:manage',    '缓存管理',     3, 1, '/api/v1/system/cache/permissions', 'DELETE', 7, 1),
 (72, 'system:health',          '健康检查',     3, 1, '/api/v1/system/health',       'GET',  8, 1),
 (73, 'system:online:list',     '在线用户查询', 3, 1, '/api/v1/system/online-users', 'GET',  9, 1),
 (74, 'system:online:kick',     '强制下线',     3, 1, '/api/v1/system/online-users/{sessionId}', 'DELETE', 10, 1),
 (75, 'system:loginlock:manage','登录锁定管理', 3, 1, '/api/v1/system/login-locks',  'GET', 11, 1),
 (76, 'system:grant:manage',    '临时授权管理', 3, 1, '/api/v1/system/grants/expire', 'POST', 12, 1),
 (77, 'system:export:manage',   '导出任务管理', 3, 1, '/api/v1/export-tasks/cleanup', 'POST', 13, 1),
 -- 内容域（成员A / 成员B / 成员D 的功能点，用于权限矩阵覆盖全系统）
 (80, 'article:list',           '文章查询',   2, 9,  '/api/v1/articles',            'GET',    1, 1),
 (81, 'article:add',            '文章新增',   2, 9,  '/api/v1/articles',            'POST',   2, 1),
 (82, 'article:edit',           '文章修改',   2, 9,  '/api/v1/articles/{id}',       'PUT',    3, 1),
 (83, 'article:delete',         '文章删除',   2, 9,  '/api/v1/articles/{id}',       'DELETE', 4, 1),
 (84, 'article:submit',         '提交初审',   2, 9,  '/api/v1/articles/{id}/submit','POST',   5, 1),
 (85, 'article:audit',          '内容审核',   2, 9,  '/api/v1/articles/{id}/audit', 'POST',   6, 1),
 (86, 'article:publish',        '发布/排期',  2, 9,  '/api/v1/articles/{id}/publish','POST',  7, 1),
 (87, 'article:offline',        '下架',       2, 9,  '/api/v1/articles/{id}/offline','POST',  8, 1),
 (88, 'article:withdraw',       '撤回',       2, 9,  '/api/v1/articles/{id}/withdraw','POST', 9, 1),
 (89, 'article:archive',        '归档',       2, 9,  '/api/v1/articles/{id}/archive','POST', 10, 1),
 (90, 'category:list',          '分类查询',   2, 10, '/api/v1/categories',          'GET',    1, 1),
 (91, 'category:add',           '分类新增',   2, 10, '/api/v1/categories',          'POST',   2, 1),
 (92, 'category:edit',          '分类修改',   2, 10, '/api/v1/categories/{id}',     'PUT',    3, 1),
 (93, 'category:delete',        '分类删除',   2, 10, '/api/v1/categories/{id}',     'DELETE', 4, 1),
 (94, 'category:audit',         '分类审批',   2, 10, '/api/v1/categories/{id}/audit','POST',  5, 1),
 (95, 'tag:list',               '标签查询',   2, 11, '/api/v1/tags',                'GET',    1, 1),
 (96, 'tag:add',                '标签新增',   2, 11, '/api/v1/tags',                'POST',   2, 1),
 (97, 'tag:edit',               '标签修改',   2, 11, '/api/v1/tags/{id}',           'PUT',    3, 1),
 (98, 'tag:delete',             '标签删除',   2, 11, '/api/v1/tags/{id}',           'DELETE', 4, 1),
 (99, 'report:view',            '报表查看',   2, 12, '/api/v1/reports',             'GET',    1, 1),
 (100,'report:export',          '报表导出',   3, 12, '/api/v1/reports/export',      'GET',    2, 1);

-- ---- 用户（统一口令 123456）----
INSERT INTO `sys_user` (`id`, `username`, `password`, `nickname`, `phone`, `email`, `dept_id`, `status`, `create_by`) VALUES
 (1, 'admin',   '$2a$10$kJvAcxlGdVMsXxr.qHmxd.eQbVnHijyLQpixVXM69OA7zRYm9WnAe', '系统管理员', '13800000001', 'admin@lab.com',   200, 1, 0),
 (2, 'chief',   '$2a$10$kJvAcxlGdVMsXxr.qHmxd.eQbVnHijyLQpixVXM69OA7zRYm9WnAe', '王主编',     '13800000002', 'chief@lab.com',   100, 1, 1),
 (3, 'editor',  '$2a$10$kJvAcxlGdVMsXxr.qHmxd.eQbVnHijyLQpixVXM69OA7zRYm9WnAe', '李编辑',     '13800000003', 'editor@lab.com',  101, 1, 1),
 (4, 'auditor', '$2a$10$kJvAcxlGdVMsXxr.qHmxd.eQbVnHijyLQpixVXM69OA7zRYm9WnAe', '张审核',     '13800000004', 'auditor@lab.com', 101, 1, 1),
 (5, 'author',  '$2a$10$kJvAcxlGdVMsXxr.qHmxd.eQbVnHijyLQpixVXM69OA7zRYm9WnAe', '赵投稿',     '13800000005', 'author@lab.com',  102, 1, 1),
 (6, 'viewer',  '$2a$10$kJvAcxlGdVMsXxr.qHmxd.eQbVnHijyLQpixVXM69OA7zRYm9WnAe', '只读访客',   '13800000006', 'viewer@lab.com',  202, 1, 1);

-- ---- 用户-角色 ----
INSERT INTO `sys_user_role` (`user_id`, `role_id`) VALUES
 (1, 1),  -- admin   → 超级管理员
 (2, 2),  -- chief   → 主编
 (3, 3),  -- editor  → 编辑
 (4, 4),  -- auditor → 审核员
 (5, 5),  -- author  → 投稿人
 (6, 6);  -- viewer  → 只读访客

-- ---- 角色-权限 ----
-- 超级管理员：全部权限点
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT 1, id FROM `sys_permission`;

-- 主编（内容域全流程 + 审批中心可见 + 可发起回收 + 可查看本部门及以下用户）
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`) VALUES
 (2, 2), (2, 6), (2, 8), (2, 9), (2, 10), (2, 11), (2, 12),
 (2, 20), (2, 27),
 (2, 60), (2, 61), (2, 64), (2, 65), (2, 66),
 (2, 80), (2, 81), (2, 82), (2, 83), (2, 84), (2, 85), (2, 86), (2, 87), (2, 88), (2, 89),
 (2, 90), (2, 94), (2, 95), (2, 99), (2, 100);

-- 编辑（编辑 + 分类维护 + 可查看本部门用户，用于演示数据权限「本部门」）
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`) VALUES
 (3, 2), (3, 8), (3, 9), (3, 10), (3, 11),
 (3, 20),
 (3, 60), (3, 61), (3, 64),
 (3, 80), (3, 81), (3, 82), (3, 84),
 (3, 90), (3, 91), (3, 92), (3, 95), (3, 96), (3, 97);

-- 审核员（只审核）
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`) VALUES
 (4, 8), (4, 9),
 (4, 80), (4, 85), (4, 90), (4, 95);

-- 投稿人（只碰自己的内容）
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`) VALUES
 (5, 8), (5, 9),
 (5, 60), (5, 61), (5, 64),
 (5, 80), (5, 81), (5, 82), (5, 84), (5, 88),
 (5, 95);

-- 只读访客（权限很少，用于演示 403；但"申请授权"是所有用户的自助能力，必须有）
INSERT INTO `sys_role_permission` (`role_id`, `permission_id`) VALUES
 (6, 6), (6, 8), (6, 60), (6, 61), (6, 64), (6, 80), (6, 95);

-- ---- 临时授权演示数据：editor 曾有一条已过期的临时角色（ROLE_AUDITOR），到期时间在昨天 ----
INSERT INTO `sys_user_role` (`user_id`, `role_id`, `start_time`, `end_time`, `create_by`) VALUES
 (3, 4, DATE_SUB(NOW(), INTERVAL 2 DAY), DATE_SUB(NOW(), INTERVAL 1 DAY), 1),   -- 已过期，等定时任务回收
 (3, 5, NOW(), DATE_ADD(NOW(), INTERVAL 7 DAY), 1);                             -- 还有效（7 天后到期）

-- ---- 审批工单演示数据 ----
-- 工单 1：viewer 申请 ROLE_AUTHOR，待审批（status=0）
INSERT INTO `sys_apply_approval`
 (`apply_no`, `apply_type`, `applicant_id`, `target_user_id`, `target_role_id`, `apply_content`, `apply_reason`, `status`, `create_by`) VALUES
 ('AP202611100001', 1, 6, 6, 5, '5', '需要投稿权限，本周要交两篇运营稿', 0, 6),
-- 工单 2：author 申请权限变更（给 ROLE_AUTHOR 增加 article:add 之外的 tag:add 等），审批中（status=1）
 ('AP202611100002', 2, 5, 5, 5, '96,97,98', '投稿时想同时维护标签，免得每次都找编辑', 1, 5),
-- 工单 3：已通过的角色申请（历史留痕）
 ('AP202611090001', 1, 3, 3, 5, '5', '兼任投稿，需要投稿人角色', 2, 3);

-- 工单 3 的审批信息（已通过）
UPDATE `sys_apply_approval`
SET `approver_id` = 1, `approve_opinion` = '同意，作为编辑兼任投稿人', `approve_time` = '2026-11-09 10:20:00'
WHERE `apply_no` = 'AP202611090001';

-- ---- 审批流水 ----
INSERT INTO `sys_apply_approval_log` (`apply_id`, `action`, `operator_id`, `operator_name`, `opinion`, `create_time`) VALUES
 (1, 'SUBMIT', 6, '只读访客', '提交角色申请：投稿人', '2026-11-10 09:05:00'),
 (2, 'SUBMIT', 5, '赵投稿',   '提交权限变更申请：标签维护', '2026-11-10 09:20:00'),
 (2, 'CLAIM',  1, '系统管理员','领取工单', '2026-11-10 09:30:00'),
 (3, 'SUBMIT', 3, '李编辑',   '提交角色申请：投稿人', '2026-11-09 10:00:00'),
 (3, 'CLAIM',  1, '系统管理员','领取工单', '2026-11-09 10:10:00'),
 (3, 'APPROVE',1, '系统管理员','同意，作为编辑兼任投稿人', '2026-11-09 10:20:00'),
 (3, 'EFFECT', 1, '系统管理员','授权落库：user_role 新增 1 条', '2026-11-09 10:20:00');

-- ============================================================================
--  四、自检
-- ============================================================================
SELECT 'sys_dept' AS tbl, COUNT(*) AS rows_cnt FROM sys_dept
UNION ALL SELECT 'sys_user',              COUNT(*) FROM sys_user
UNION ALL SELECT 'sys_role',              COUNT(*) FROM sys_role
UNION ALL SELECT 'sys_permission',        COUNT(*) FROM sys_permission
UNION ALL SELECT 'sys_user_role',         COUNT(*) FROM sys_user_role
UNION ALL SELECT 'sys_role_permission',   COUNT(*) FROM sys_role_permission
UNION ALL SELECT 'sys_apply_approval',    COUNT(*) FROM sys_apply_approval
UNION ALL SELECT 'sys_apply_approval_log',COUNT(*) FROM sys_apply_approval_log
UNION ALL SELECT 'sys_oper_log',          COUNT(*) FROM sys_oper_log;
