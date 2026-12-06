-- ============================================================================
--  CMS 四域合一 V2 · 统一建库脚本
--  21 张表 · MySQL 8.0 / InnoDB / utf8mb4
--
--  设计依据：《00-体系冻结总纲.md》第 4 章
--  执行顺序：01-schema.sql → 02-seed.sql → 03-verify.sql
--  可重复执行：全部 CREATE TABLE IF NOT EXISTS，无 DROP，不会毁数据
--
--  【与四份原始脚本的差异，逐条记录】
--    1. cms_category       : 以 B 为准（category_code / sort_no / is_leaf / 5 态 status），
--                            A 的 sort / audit_status 两列删除
--    2. cms_category_audit_log : 以 B 为准（change_type / applicant_* / change_snapshot / 13 列），
--                            A 的 audit_stage 删除
--    3. cms_tag / cms_article_tag : 以 B 为准，加 description / bind_by / bind_time
--    4. sys_oper_log       : 以 D 为准（user_id / action / result_status / log_state 五态），
--                            补 A/C 的 oper_desc、response_result、审计四字段
--    5. sys_login_log      : 以 A/C 为准（字段名 ip、user_agent、login_status），补 D 的 login_location
--    6. cms_article_index  : 以 D 为准，补 A 的 keywords、index_status
--    7. sys_report         : 以 D 为准（指标-值结构），A 的 result_json 快照结构废弃
--    8. 索引               : 合并 D 的 03_optimize.sql 四条优化（user_id+create_time 等）
-- ============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ============================================================================
--  一、权限域（9 张）   主责：成员C
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. sys_dept 部门表（树形，dataScope 的基础）
--    ancestors 存 "0,100,101"，配合 FIND_IN_SET 一次查出整棵子树
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_dept` (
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
-- 2. sys_user 用户表
--    注意：无 super_admin 列 —— 超管是登录时按 ROLE_ADMIN 算出来的（AuthServiceImpl:164）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_user` (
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
-- 3. sys_role 角色表
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_role` (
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
-- 4. sys_permission 权限表（三级：菜单 / 按钮 / 接口）
--    字段用 C 的 perm_type / http_method，A 的 type / method 已废弃
--    permission_code 并存两套命名（两段式 article:view、三段式 system:user:list），
--    这是历史事实，不要试图统一（见总纲 3.5）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_permission` (
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `permission_code` VARCHAR(100)    NOT NULL                COMMENT '权限编码，如 article:view 或 system:user:add',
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
-- 5. sys_user_role 用户角色关联表（含临时授权）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_user_role` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '用户ID（逻辑外键 sys_user.id）',
    `role_id`     BIGINT UNSIGNED NOT NULL                COMMENT '角色ID（逻辑外键 sys_role.id）',
    `start_time`  DATETIME        NULL     DEFAULT NULL   COMMENT '授权生效时间（NULL=立即生效）',
    `end_time`    DATETIME        NULL     DEFAULT NULL   COMMENT '授权到期时间（NULL=永久；到期由定时任务回收）',
    `apply_id`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '来源工单ID（临时授权审批通过后写入）',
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
-- 6. sys_role_permission 角色权限关联表
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_role_permission` (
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
-- 7. sys_apply_approval 授权申请审批表
--    状态机：0 已申请(待审批) → 1 审批中(已领取) → 2 已通过 / 3 已驳回
--           0 → 4 已撤销
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_apply_approval` (
    `id`                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `apply_no`          VARCHAR(32)     NOT NULL                COMMENT '工单号，如 AP202611100001',
    `apply_type`        TINYINT         NOT NULL                COMMENT '类型：1=角色申请 2=权限变更 3=权限回收',
    `applicant_id`      BIGINT UNSIGNED NOT NULL                COMMENT '申请人ID',
    `target_user_id`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '目标用户ID（角色申请=申请人本人；回收=被回收人）',
    `target_role_id`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '目标角色ID',
    `apply_content`     TEXT            NULL                    COMMENT '申请内容：角色ID列表 / 权限ID列表',
    `before_content`    TEXT            NULL                    COMMENT '变更前快照（权限变更/回收用）',
    `apply_reason`      VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '申请理由',
    `status`            TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0=已申请 1=审批中 2=已通过 3=已驳回 4=已撤销',
    `approver_id`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '审批人ID',
    `approve_opinion`   VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '审批意见（驳回必填）',
    `approve_time`      DATETIME        NULL     DEFAULT NULL   COMMENT '审批时间',
    `effect_start_time` DATETIME        NULL     DEFAULT NULL   COMMENT '生效起始（临时授权用）',
    `effect_end_time`   DATETIME        NULL     DEFAULT NULL   COMMENT '生效截止（到期自动回收）',
    `version`           INT             NOT NULL DEFAULT 0      COMMENT '乐观锁版本号（并发审批保护）',
    `create_by`         BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`         BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`           TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_apply_no` (`apply_no`),
    KEY `idx_apply_applicant` (`applicant_id`),
    KEY `idx_apply_status_time` (`status`, `create_time`),
    KEY `idx_apply_type` (`apply_type`),
    KEY `idx_apply_target_user` (`target_user_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '授权申请审批表';

-- ---------------------------------------------------------------------------
-- 8. sys_apply_approval_log 审批流水表（只增不改，一次动作一条）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_apply_approval_log` (
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `apply_id`      BIGINT UNSIGNED NOT NULL                COMMENT '工单ID（逻辑外键 sys_apply_approval.id）',
    `action`        VARCHAR(20)     NOT NULL                COMMENT '动作：SUBMIT/CLAIM/APPROVE/REJECT/CANCEL/EFFECT',
    `operator_id`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '操作人ID',
    `operator_name` VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '操作人昵称（冗余）',
    `opinion`       VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '意见/说明',
    `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    PRIMARY KEY (`id`),
    KEY `idx_aal_apply` (`apply_id`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '审批流水表';

-- ---------------------------------------------------------------------------
-- 9. sys_export_task 异步导出任务表
--    状态机：0 排队 → 1 执行中 → 2 成功 / 3 失败；到期 → 4 已过期
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_export_task` (
    `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_no`        VARCHAR(32)     NOT NULL                COMMENT '任务号，如 EX20261124153000A1B2',
    `task_type`      TINYINT         NOT NULL                COMMENT '类型：1=用户导出 2=操作日志导出',
    `task_name`      VARCHAR(100)    NOT NULL                COMMENT '任务名称（列表展示）',
    `params_json`    VARCHAR(1000)   NULL     DEFAULT NULL   COMMENT '筛选条件快照（JSON）',
    `status`         TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0=排队 1=执行中 2=成功 3=失败 4=已过期',
    `progress`       INT             NOT NULL DEFAULT 0      COMMENT '进度 0~100',
    `total_rows`     INT             NULL     DEFAULT NULL   COMMENT '导出总行数',
    `file_name`      VARCHAR(200)    NULL     DEFAULT NULL   COMMENT '文件名',
    `file_path`      VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '文件绝对路径（服务端内部使用）',
    `file_size`      BIGINT          NULL     DEFAULT NULL   COMMENT '文件字节数',
    `error_msg`      VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '失败原因',
    `requester_id`   BIGINT UNSIGNED NOT NULL                COMMENT '发起人ID',
    `requester_name` VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '发起人昵称（冗余）',
    `start_time`     DATETIME        NULL     DEFAULT NULL   COMMENT '开始执行时间',
    `end_time`       DATETIME        NULL     DEFAULT NULL   COMMENT '结束时间',
    `expire_time`    DATETIME        NULL     DEFAULT NULL   COMMENT '文件过期时间',
    `create_by`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`        TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_no` (`task_no`),
    KEY `idx_et_requester` (`requester_id`, `create_time`),
    KEY `idx_et_status` (`status`, `create_time`),
    KEY `idx_et_expire` (`expire_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '异步导出任务表';

-- ============================================================================
--  二、分类与标签域（4 张）   主责：成员B
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 10. cms_category 内容分类表（自关联多级树，5 态）
--     status: 0=草稿 1=待审批 2=已启用 3=已驳回 4=已停用
--     ⚠️ 无唯一索引：重名/重码由业务代码查重（同级重名 12004）。
--        加 uk(code, deleted) 会在"建-删-建-删"第二轮撞键。
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_category` (
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `parent_id`     BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '父分类ID，0=顶级',
    `category_code` VARCHAR(50)     NOT NULL                COMMENT '分类编码，业务唯一',
    `category_name` VARCHAR(50)     NOT NULL                COMMENT '分类名称',
    `level`         TINYINT         NOT NULL DEFAULT 1      COMMENT '层级：1/2/3，最大 3 级',
    `sort_no`       INT             NOT NULL DEFAULT 0      COMMENT '同级排序号，越小越前',
    `status`        TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0=草稿 1=待审批 2=已启用 3=已驳回 4=已停用',
    `is_leaf`       TINYINT         NOT NULL DEFAULT 1      COMMENT '是否末级：0=否 1=是',
    `description`   VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '分类描述',
    `create_by`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    KEY `idx_cat_parent` (`parent_id`),
    KEY `idx_cat_status_sort` (`status`, `sort_no`),
    KEY `idx_cat_code` (`category_code`),
    KEY `idx_cat_name` (`category_name`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '内容分类表';

-- ---------------------------------------------------------------------------
-- 11. cms_category_audit_log 分类变更审批流水表
--      只增不改：无审计四字段，只有 create_time（B 的实体也不继承 BaseEntity）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_category_audit_log` (
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `category_id`     BIGINT UNSIGNED NOT NULL                COMMENT '分类ID（逻辑外键 cms_category.id）',
    `change_type`     TINYINT         NOT NULL                COMMENT '变更类型：1=新增 2=编辑 3=启用 4=停用 5=删除',
    `applicant_id`    BIGINT UNSIGNED NOT NULL                COMMENT '申请人ID',
    `applicant_name`  VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '申请人昵称（冗余）',
    `approver_id`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '审批人ID',
    `approver_name`   VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '审批人昵称（冗余）',
    `audit_result`    TINYINT         NULL     DEFAULT NULL   COMMENT '审批结论：0=待审批 1=通过 2=驳回',
    `audit_opinion`   VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '审批意见（驳回必填）',
    `change_snapshot` JSON            NULL                    COMMENT '变更快照（JSON，含变更前后字段值）',
    `apply_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交申请时间',
    `audit_time`      DATETIME        NULL     DEFAULT NULL   COMMENT '审批完成时间',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_cal_category` (`category_id`, `apply_time`),
    KEY `idx_cal_result` (`audit_result`, `apply_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '分类变更审批流水表';

-- ---------------------------------------------------------------------------
-- 12. cms_tag 标签表
--     ⚠️ 无唯一索引（同 cms_category 的理由：软删后重建同名会撞键，靠代码查重 12007）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_tag` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `tag_name`    VARCHAR(50)     NOT NULL                COMMENT '标签名称',
    `use_count`   INT             NOT NULL DEFAULT 0      COMMENT '被引用次数（冗余，用于热度排序）',
    `status`      TINYINT         NOT NULL DEFAULT 1      COMMENT '状态：0=停用 1=启用',
    `description` VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '标签描述',
    `create_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    KEY `idx_tag_name` (`tag_name`),
    KEY `idx_tag_use_count` (`use_count`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '标签表';

-- ---------------------------------------------------------------------------
-- 13. cms_article_tag 文章标签关联表
--     ⚠️ 无唯一索引（关键）：B 的"解绑→再绑同一标签"依赖软删行复活（UPDATE deleted=1→0）。
--        一旦加 uk(article_id,tag_id,deleted)，第二次解绑必然 1062 撞键。
--     bind_by / bind_time 是业务字段（谁在什么时候打的标），与审计四字段不同
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_article_tag` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `article_id`  BIGINT UNSIGNED NOT NULL                COMMENT '文章ID（逻辑外键 cms_article.id）',
    `tag_id`      BIGINT UNSIGNED NOT NULL                COMMENT '标签ID（逻辑外键 cms_tag.id）',
    `bind_by`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '打标人ID',
    `bind_time`   DATETIME        NULL     DEFAULT NULL   COMMENT '打标时间',
    `create_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`     TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    KEY `idx_at_article` (`article_id`),
    KEY `idx_at_tag` (`tag_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '文章标签关联表';

-- ============================================================================
--  三、文章域（3 张）   主责：成员A
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 14. cms_article 文章主表（10 态状态机）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_article` (
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `title`         VARCHAR(200)    NOT NULL                COMMENT '文章标题',
    `summary`       VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '摘要',
    `cover_url`     VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '封面图URL',
    `content`       LONGTEXT        NULL     DEFAULT NULL   COMMENT '正文内容',
    `category_id`   BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '分类ID（逻辑外键 cms_category.id）',
    `status`        TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0=草稿 1=待编辑初审 2=待主编终审 3=已通过待发布 4=已驳回 5=已发布 6=定时待发 7=已撤回 8=已下架 9=已归档',
    `author_id`     BIGINT UNSIGNED NOT NULL                COMMENT '作者ID（逻辑外键 sys_user.id）',
    `publisher_id`  BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '发布人ID（逻辑外键 sys_user.id）',
    `publish_time`  DATETIME        NULL     DEFAULT NULL   COMMENT '实际发布时间',
    `schedule_time` DATETIME        NULL     DEFAULT NULL   COMMENT '排期发布时间',
    `is_top`        TINYINT         NOT NULL DEFAULT 0      COMMENT '是否置顶：0=否 1=是',
    `view_count`    INT             NOT NULL DEFAULT 0      COMMENT '浏览量',
    `version`       INT             NOT NULL DEFAULT 0      COMMENT '乐观锁版本号（MyBatis-Plus @Version）',
    `create_by`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`     BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`       TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    KEY `idx_art_status` (`status`),
    KEY `idx_art_category` (`category_id`),
    KEY `idx_art_author` (`author_id`),
    KEY `idx_art_status_time` (`status`, `create_time`),
    -- 支撑列表页默认排序 ORDER BY create_time DESC, id DESC，并消除 filesort
    -- 实测（5 万行）：Table scan + filesort 19.3ms → Backward index scan 0.04ms
    KEY `idx_art_deleted_time` (`deleted`, `create_time`),
    KEY `idx_art_status_schedule` (`status`, `schedule_time`),
    KEY `idx_art_title` (`title`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '文章主表';

-- ---------------------------------------------------------------------------
-- 15. cms_article_audit_log 文章审核流水表
--     REJECTED 是单一状态，靠 audit_stage 区分"初审驳回"还是"终审驳回"
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_article_audit_log` (
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `article_id`      BIGINT UNSIGNED NOT NULL                COMMENT '文章ID（逻辑外键 cms_article.id）',
    `audit_stage`     TINYINT         NOT NULL                COMMENT '审核环节：1=编辑初审 2=主编终审',
    `auditor_id`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '审核人ID（逻辑外键 sys_user.id）',
    `result`          TINYINT         NOT NULL                COMMENT '审核结论：1=通过 2=驳回',
    `opinion`         VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '审核意见（驳回时必填）',
    `audit_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '审核时间',
    `article_version` INT             NULL     DEFAULT NULL   COMMENT '审核时的文章版本号',
    `create_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    -- (article_id, audit_time) 直接支撑详情页"按 article_id 取流水并排序"，消除 filesort
    KEY `idx_aal_article_time` (`article_id`, `audit_time`),
    KEY `idx_aal_audit_time` (`audit_time`),
    KEY `idx_aal_auditor` (`auditor_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '文章审核流水表';

-- ---------------------------------------------------------------------------
-- 16. cms_article_version 文章版本快照表（只增不改，实体不继承 BaseEntity）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_article_version` (
    `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `article_id`       BIGINT UNSIGNED NOT NULL                COMMENT '文章ID（逻辑外键 cms_article.id）',
    `version_no`       INT             NOT NULL                COMMENT '版本号，从 1 递增',
    `title_snapshot`   VARCHAR(200)    NOT NULL                COMMENT '标题快照',
    `content_snapshot` LONGTEXT        NULL     DEFAULT NULL   COMMENT '正文快照',
    `modifier_id`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '修改人ID（逻辑外键 sys_user.id）',
    `modify_remark`    VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '修改说明',
    `create_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `deleted`          TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_article_version` (`article_id`, `version_no`, `deleted`),
    KEY `idx_av_modifier` (`modifier_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '文章版本快照表';

-- ============================================================================
--  四、日志 / 检索 / 报表域（5 张）   主责：成员D
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 17. sys_oper_log 操作日志表（@OperLog 切面异步写入）
--     ✅ 唯一写入方：A 的 WebLogAspect（D 的 OperLogAspect 已删除）
--     result_status: 1=成功 / 0=失败   ← 注意与 sys_login_log 口径不同！
--     log_state: 0=已采集 1=已匹配 2=已告警 3=审计中 4=已闭环
--
--     字段来源：D 的 21 列 + A/C 的 oper_desc、response_result + 审计四字段
--     （保留审计四字段是因为 A 的 WebLogAspect 依赖 AuditMetaObjectHandler 自动填充）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_oper_log` (
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `user_id`         BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '操作人ID，未登录留空',
    `user_name`       VARCHAR(50)     NULL     DEFAULT NULL   COMMENT '操作人账号快照',
    `module`          VARCHAR(50)     NOT NULL                COMMENT '业务模块，取自 @OperLog.module',
    `action`          VARCHAR(30)     NOT NULL                COMMENT '操作类型，取自 OperType.name()',
    `oper_desc`       VARCHAR(200)    NULL     DEFAULT NULL   COMMENT '操作描述，取自 @OperLog.desc',
    `request_uri`     VARCHAR(255)    NOT NULL                COMMENT '请求路径',
    `request_method`  VARCHAR(10)     NOT NULL DEFAULT 'POST' COMMENT 'GET/POST/PUT/DELETE',
    `req_param`       TEXT            NULL                    COMMENT '请求参数JSON（脱敏后截断2000字符）',
    `response_result` TEXT            NULL                    COMMENT '响应结果（仅 saveResult=true 时记录）',
    `resp_code`       INT             NULL     DEFAULT NULL   COMMENT '返回码，取自统一返回体',
    `result_status`   TINYINT         NOT NULL DEFAULT 1      COMMENT '结果：1=成功 0=失败',
    `error_msg`       VARCHAR(1000)   NULL     DEFAULT NULL   COMMENT '异常摘要',
    `cost_ms`         BIGINT          NULL     DEFAULT NULL   COMMENT '方法耗时（毫秒）',
    `client_ip`       VARCHAR(64)     NULL     DEFAULT NULL   COMMENT '客户端IP，兼容IPv6',
    `trace_id`        VARCHAR(64)     NULL     DEFAULT NULL   COMMENT '链路ID，5秒内相同 trace_id+uri 去重',
    `log_state`       TINYINT         NOT NULL DEFAULT 0      COMMENT '审计状态：0=已采集 1=已匹配 2=已告警 3=审计中 4=已闭环',
    `rule_code`       VARCHAR(32)     NULL     DEFAULT NULL   COMMENT '命中的审计规则编号',
    `alert_level`     TINYINT         NULL     DEFAULT NULL   COMMENT '告警等级：1=低 2=中 3=高',
    `auditor_id`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '认领告警的审计人',
    `audit_result`    VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '审计结论与整改措施',
    `close_time`      DATETIME        NULL     DEFAULT NULL   COMMENT '闭环时间',
    `create_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '日志时间',
    `update_by`       BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    -- 合并 D 的 03_optimize.sql 实测优化：
    --   (user_id, create_time) 20.7ms → 0.099ms（"我的操作记录"）
    --   (module, create_time)  23.1ms → 2.5ms  （按模块筛日志）
    KEY `idx_ol_user_time` (`user_id`, `create_time`),
    KEY `idx_ol_module_time` (`module`, `create_time`),
    KEY `idx_ol_action` (`action`),
    KEY `idx_ol_state_time` (`log_state`, `create_time`),
    KEY `idx_ol_result_time` (`result_status`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '操作日志表';

-- ---------------------------------------------------------------------------
-- 18. sys_oper_log_history 操作日志归档表（结构同主表，ID 不自增）
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_oper_log_history` LIKE `sys_oper_log`;
ALTER TABLE `sys_oper_log_history` MODIFY COLUMN `id` BIGINT UNSIGNED NOT NULL COMMENT '主键，沿用原表ID';

-- ---------------------------------------------------------------------------
-- 19. sys_login_log 登录日志表（认证审计）
--     ✅ 唯一写入方：C 的 AuthServiceImpl → LoginLogService.record(...)
--     login_status: 1=成功 / 2=失败   ← 与 sys_oper_log 的 1/0 不同口径，这是有意的
--     字段来源：A/C 的 13 列 + D 的 login_location
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_login_log` (
    `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `username`       VARCHAR(50)     NOT NULL                COMMENT '登录名（失败时也记，用于排查撞库）',
    `user_id`        BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '用户ID（用户名不存在时为空）',
    `ip`             VARCHAR(64)     NULL     DEFAULT NULL   COMMENT '登录IP',
    `login_location` VARCHAR(100)    NULL     DEFAULT NULL   COMMENT 'IP归属地（异地登录规则用）',
    `user_agent`     VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '浏览器/客户端标识',
    `login_status`   TINYINT         NOT NULL                COMMENT '结果：1=成功 2=失败',
    `message`        VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '说明：登录成功 / 密码错误 / 账号锁定 / 账号禁用',
    `login_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登录时间',
    `create_by`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`      BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`        TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    KEY `idx_ll_username_time` (`username`, `login_time`),
    KEY `idx_ll_status_time` (`login_status`, `login_time`),
    KEY `idx_ll_ip_time` (`ip`, `login_time`),
    KEY `idx_ll_time` (`login_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '登录日志表';

-- ---------------------------------------------------------------------------
-- 20. cms_article_index 文章检索索引表
--     检索不查文章主表（主表字段多、正文长，模糊匹配会全表扫）
--     字段来源：D 的 summary/tag_names/publish_time/heat + A 的 keywords/index_status
--     uk_article_id 是单列唯一（不用 (article_id, deleted)）：D 的 upsert 依赖它，
--     且索引表不做软删，重新索引是 UPDATE 不是新建
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `cms_article_index` (
    `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `article_id`   BIGINT UNSIGNED NOT NULL                COMMENT '文章ID（逻辑外键 cms_article.id）',
    `title`        VARCHAR(200)    NOT NULL                COMMENT '标题（冗余，避免回表）',
    `summary`      VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '摘要',
    `keywords`     VARCHAR(500)    NULL     DEFAULT NULL   COMMENT '关键词（空格分隔，用于 LIKE 检索）',
    `category_id`  BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '分类ID（冗余）',
    `tag_names`    VARCHAR(255)    NULL     DEFAULT NULL   COMMENT '标签名，逗号拼接',
    `publish_time` DATETIME        NULL     DEFAULT NULL   COMMENT '发布时间',
    `heat`         INT             NOT NULL DEFAULT 0      COMMENT '热度（浏览+点赞加权）',
    `index_status` TINYINT         NOT NULL DEFAULT 1      COMMENT '索引状态：0=已失效 1=有效',
    -- 说明：D 原表还有一列 update_at（DEFAULT CURRENT_TIMESTAMP ON UPDATE），
    --       与下面的审计列 update_time 语义完全重复。合并时删除，统一用 update_time。
    `create_by`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ai_article` (`article_id`),
    KEY `idx_ai_cat_time` (`category_id`, `publish_time`),
    KEY `idx_ai_heat` (`heat`),
    KEY `idx_ai_status` (`index_status`),
    FULLTEXT KEY `ft_ai_title_summary` (`title`, `summary`) WITH PARSER ngram
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '文章检索索引表';

-- ---------------------------------------------------------------------------
-- 21. sys_report 统计报表表（指标-值结构）
--     四元组唯一索引防止定时任务重复生成同一天的数据（D 的 upsert 依赖它）
--     ⚠️ A 的旧结构（report_name / result_json 快照）已废弃
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `sys_report` (
    `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `stat_dim`     VARCHAR(30)     NOT NULL                COMMENT '维度：content/audit/user/oper',
    `stat_period`  VARCHAR(20)     NOT NULL                COMMENT '周期：day/week/month',
    `metric_code`  VARCHAR(50)     NOT NULL                COMMENT '指标编码，如 article_publish_cnt',
    `metric_value` DECIMAL(18,2)   NOT NULL DEFAULT 0.00   COMMENT '指标值',
    `stat_date`    DATE            NOT NULL                COMMENT '统计归属日期（周报取周一，月报取1号）',
    `create_by`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '创建人ID',
    `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '生成时间',
    `update_by`    BIGINT UNSIGNED NULL     DEFAULT NULL   COMMENT '更新人ID',
    `update_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`      TINYINT         NOT NULL DEFAULT 0      COMMENT '逻辑删除：0=未删除 1=已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_report` (`stat_dim`, `stat_period`, `metric_code`, `stat_date`),
    KEY `idx_report_date` (`stat_date`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '统计报表表';

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
--  建表完成：21 张
--    权限域 9：sys_dept, sys_user, sys_role, sys_permission, sys_user_role,
--              sys_role_permission, sys_apply_approval, sys_apply_approval_log, sys_export_task
--    分类标签 4：cms_category, cms_category_audit_log, cms_tag, cms_article_tag
--    文章域 3：cms_article, cms_article_audit_log, cms_article_version
--    日志报表 5：sys_oper_log, sys_oper_log_history, sys_login_log, cms_article_index, sys_report
-- ============================================================================
