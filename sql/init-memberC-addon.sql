-- =============================================================================
-- 成员C 权限域 · 主工程库(cms_db)增量脚本（addon）
--
-- 用途：把「用户角色权限与授权审批」这一域需要的表结构，加到主工程已有的库上。
-- 执行顺序：先跑主工程 sql/init.sql（它建 17 张表、写演示数据），再跑本脚本。
-- 执行方式（只跑一次，MySQL 8 的 ADD COLUMN 不支持 IF NOT EXISTS）：
--     mysql -u root -p cms_db < sql/init-memberC-addon.sql
--
-- 为什么用"增量"而不是"整库覆盖"：
--   主工程 sql/init.sql 里已经有 sys_user / sys_role / sys_permission / sys_user_role /
--   sys_role_permission / sys_apply_approval 六张表，且成员A/B/D 的文章、分类、日志数据都在里面。
--   直接换成成员C 的整库脚本会把这些数据全部冲掉。所以这里只做两件事：
--     1) 给六张表补上成员C 需要、主工程没有的列（只加列，不改已有列的类型与含义）；
--     2) 新建成员C 独有的三张表：sys_dept / sys_apply_approval_log / sys_export_task。
--
-- 唯一的例外是 sys_permission 的 perm_type / http_method / icon：
--   主工程用 type / method 两列表达同样的语义，成员C 的实体按 perm_type / http_method 映射。
--   本脚本把两列都留着，并把主工程已有数据按 type → perm_type、method → http_method 复制一份
--   （见脚本末尾的数据迁移段），做到"一套数据、两种列名"，两边代码都能读到值。
-- =============================================================================

USE `cms_db`;

-- ---------------------------------------------------------------------------
-- 1. 六张已有表：补列
-- ---------------------------------------------------------------------------

-- 1.1 sys_user.dept_id —— 数据权限的依据（本人 / 本部门 / 本部门及以下）
ALTER TABLE `sys_user`
    ADD COLUMN `dept_id` BIGINT UNSIGNED NULL DEFAULT NULL
        COMMENT '所属部门ID（逻辑外键 sys_dept.id，数据权限依据）' AFTER `email`,
    ADD KEY `idx_user_dept` (`dept_id`);

-- 1.2 sys_role.data_scope —— 五档数据范围
ALTER TABLE `sys_role`
    ADD COLUMN `data_scope` TINYINT NOT NULL DEFAULT 5
        COMMENT '数据权限：1=全部 2=自定义 3=本部门 4=本部门及以下 5=仅本人' AFTER `description`;

-- 1.3 sys_permission —— 成员C 的实体映射用的三个列（type / method 保留，见数据迁移段）
ALTER TABLE `sys_permission`
    ADD COLUMN `perm_type`   TINYINT     NOT NULL DEFAULT 2
        COMMENT '类型：1=菜单 2=按钮 3=接口' AFTER `permission_name`,
    ADD COLUMN `http_method` VARCHAR(10) NULL DEFAULT NULL
        COMMENT 'HTTP方法（接口类权限有值）' AFTER `method`,
    ADD COLUMN `icon`        VARCHAR(50) NULL DEFAULT NULL
        COMMENT '菜单图标（前端用）' AFTER `http_method`;

-- 1.4 sys_user_role —— 临时授权：生效时间、到期时间、来源工单
ALTER TABLE `sys_user_role`
    ADD COLUMN `start_time` DATETIME      NULL DEFAULT NULL
        COMMENT '授权生效时间（NULL=立即生效）' AFTER `role_id`,
    ADD COLUMN `end_time`   DATETIME      NULL DEFAULT NULL
        COMMENT '授权到期时间（NULL=永久；到期由定时任务回收）' AFTER `start_time`,
    ADD COLUMN `apply_id`   BIGINT UNSIGNED NULL DEFAULT NULL
        COMMENT '来源工单ID（临时授权审批通过后写入，用于到期留痕）' AFTER `end_time`,
    ADD KEY `idx_ur_expire` (`end_time`);

-- 1.5 sys_apply_approval —— 工单号、变更前快照、生效区间、乐观锁版本号
ALTER TABLE `sys_apply_approval`
    ADD COLUMN `apply_no`          VARCHAR(32) NULL DEFAULT NULL
        COMMENT '工单号，如 AP202611100001' AFTER `id`,
    ADD COLUMN `before_content`    TEXT        NULL
        COMMENT '变更前快照（权限变更/回收用，便于对比与回滚）' AFTER `apply_content`,
    ADD COLUMN `effect_start_time` DATETIME    NULL DEFAULT NULL
        COMMENT '生效起始（临时授权用）' AFTER `approve_time`,
    ADD COLUMN `effect_end_time`   DATETIME    NULL DEFAULT NULL
        COMMENT '生效截止（临时授权用，到期自动回收）' AFTER `effect_start_time`,
    ADD COLUMN `version`           INT         NOT NULL DEFAULT 0
        COMMENT '乐观锁版本号（并发审批保护，MP @Version）' AFTER `effect_end_time`,
    ADD UNIQUE KEY `uk_apply_no` (`apply_no`);

-- 注意：uk_apply_no 建在允许 NULL 的列上，MySQL 的唯一索引允许多行 NULL，
-- 所以主工程已有的历史工单（apply_no 为 NULL）不会撞键，只有新工单需要生成工单号。

-- ---------------------------------------------------------------------------
-- 2. 成员C 独有的三张表（结构与模块工程 sql/init.sql 完全一致）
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

-- ---------------------------------------------------------------------------
-- 3. 数据迁移：主工程已有数据的列名对齐
-- ---------------------------------------------------------------------------

-- 主工程的权限点写在 type / method 上，成员C 的实体读 perm_type / http_method。
-- 这里按值复制一份，让两边都能读到（不是二选一，两套列以后都能用）。
UPDATE `sys_permission`
SET `perm_type`   = `type`,
    `http_method` = `method`
WHERE `perm_type` IS NULL OR `perm_type` = 2;

-- 主工程 4 个角色的数据范围：管理员=全部，主编=本部门及以下，编辑=本部门，投稿人=仅本人。
-- 与模块工程 seed 的口径一致（见 docs/权限矩阵.md 的数据权限一节）。
UPDATE `sys_role` SET `data_scope` = 1 WHERE `role_code` = 'ROLE_ADMIN';
UPDATE `sys_role` SET `data_scope` = 4 WHERE `role_code` = 'ROLE_CHIEF';
UPDATE `sys_role` SET `data_scope` = 3 WHERE `role_code` = 'ROLE_EDITOR';
UPDATE `sys_role` SET `data_scope` = 5 WHERE `role_code` = 'ROLE_AUTHOR';

-- ---------------------------------------------------------------------------
-- 4. 自检：以下查询都应返回 1（结构就位）或非空（数据已迁移）
-- ---------------------------------------------------------------------------
-- SELECT COUNT(*) AS dept_tables FROM information_schema.tables
--   WHERE table_schema = DATABASE() AND table_name = 'sys_dept';            -- 1
-- SELECT COUNT(*) AS new_tables FROM information_schema.tables
--   WHERE table_schema = DATABASE()
--     AND table_name IN ('sys_dept','sys_apply_approval_log','sys_export_task');  -- 3
-- SELECT COUNT(*) AS perm_with_type FROM sys_permission WHERE perm_type IS NOT NULL;
-- SELECT role_code, data_scope FROM sys_role ORDER BY id;

-- ---------------------------------------------------------------------------
-- 5. 权限点种子数据不放在本脚本里
-- ---------------------------------------------------------------------------
-- 主工程的 sys_permission 已经用掉了 id 1..N（文章域、分类域、报表域的接口权限点），
-- 成员C 的 71 个权限点如果按原 id 灌进去会撞主键，要灌必须重新编号。
-- "重新编号"属于团队要拍的决定（是两域权限点合并编号，还是各域各占号段），
-- 所以这段单独放在 sql/init-memberC-seed.sql，默认不执行，谁决定要灌谁执行。
-- 只跑本脚本时：admin 依然能进所有接口（PermissionAspect 对 ROLE_ADMIN 有兜底直通），
-- 其他角色访问成员C 的接口会 403 —— 这是"权限点还没给"，不是"校验写错了"。
