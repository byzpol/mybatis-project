-- =============================================================================
-- 成员C 权限域 · 种子数据搬到主工程库（可选，团队决定后再跑）
--
-- 前置：
--   1) 主工程 sql/init.sql 已执行（建表 + 文章/分类/日志域演示数据）
--   2) sql/init-memberC-addon.sql 已执行（补列 + 三张新表）
--   3) 本机的 MySQL 上还有模块工程的库 ssm_cms_c（sql/init.sql 建的那个）
--
-- 执行：mysql -u root -p cms_db < sql/init-memberC-seed.sql
--
-- 为什么用"跨库取数 + 按业务码映射"而不是直接灌 INSERT：
--   主工程的 sys_permission 已经占用了 id 1..N，成员C 的 71 个权限点按原 id 灌会撞主键；
--   sys_role 的 id 也是各建各的。所以这里一律按业务码（role_code / permission_code / username）
--   对齐，id 交给数据库自己生成 —— 不依赖任何一边的 id 值，换台机器也不会错位。
--
-- ⚠️ 这个脚本要求两个库在同一个 MySQL 实例上（跨库 SELECT 的前提）。
--    如果不在同一个实例，先 mysqldump ssm_cms_c 的 sys_dept / sys_permission /
--    sys_role / sys_role_permission / sys_user / sys_user_role 六张表，导入到一个
--    叫 ssm_cms_c 的临时库里，再跑本脚本。
-- =============================================================================

USE `cms_db`;

-- ---------------------------------------------------------------------------
-- 1. 角色：补上主工程没有的「审核员」「只读访客」
-- ---------------------------------------------------------------------------
INSERT INTO `sys_role` (`role_code`, `role_name`, `description`, `data_scope`, `sort`, `status`)
SELECT c.`role_code`, c.`role_name`, c.`description`, c.`data_scope`, c.`sort`, c.`status`
FROM `ssm_cms_c`.`sys_role` c
WHERE c.`deleted` = 0
  AND NOT EXISTS (SELECT 1 FROM `sys_role` m WHERE m.`role_code` = c.`role_code` AND m.`deleted` = 0);

-- ---------------------------------------------------------------------------
-- 2. 部门：主工程原本没有树形部门，整表搬过来（id 由库里生成）
--    写法上刻意不用 SELECT *：列顺序一旦变动，SELECT * 会静默错位。
-- ---------------------------------------------------------------------------
INSERT INTO `sys_dept` (`id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `leader`, `phone`, `email`, `status`, `create_by`, `deleted`)
SELECT c.`id`, c.`parent_id`, c.`ancestors`, c.`dept_name`, c.`order_num`, c.`leader`, c.`phone`, c.`email`, c.`status`, 0, 0
FROM `ssm_cms_c`.`sys_dept` c
WHERE NOT EXISTS (SELECT 1 FROM `sys_dept` m WHERE m.`id` = c.`id`);

-- 部门树是带 ancestors 的（"100,101,102" 这种路径串），父级 id 必须原样保留，
-- 所以这张表是唯一保留原 id 的——它没有和主工程的数据冲突面。

-- ---------------------------------------------------------------------------
-- 3. 权限点：按 permission_code 去重插入，先全部挂到根（parent_id = 0）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_permission`
    (`permission_code`, `permission_name`, `type`, `method`, `perm_type`, `http_method`,
     `icon`, `parent_id`, `path`, `sort`, `status`)
SELECT c.`permission_code`, c.`permission_name`, c.`perm_type`, c.`http_method`,
       c.`perm_type`, c.`http_method`, c.`icon`, 0, c.`path`, c.`sort`, c.`status`
FROM `ssm_cms_c`.`sys_permission` c
WHERE c.`deleted` = 0
  AND c.`permission_code` NOT REGEXP '^(article|category|tag|report|content):'
  AND NOT EXISTS (SELECT 1 FROM `sys_permission` m WHERE m.`permission_code` = c.`permission_code`);

-- ---------------------------------------------------------------------------
-- 4. 二级：按父级的 permission_code 把 parent_id 接回去
--    （id 是两边各自生成的，只有 code 能对齐，所以必须在插入之后再做一次回填）
-- ---------------------------------------------------------------------------
UPDATE `sys_permission` ch
    JOIN `ssm_cms_c`.`sys_permission` cp ON cp.`permission_code` = ch.`permission_code`
    JOIN `ssm_cms_c`.`sys_permission` pp ON pp.`id` = cp.`parent_id`
    JOIN `sys_permission` mp ON mp.`permission_code` = pp.`permission_code`
SET ch.`parent_id` = mp.`id`
WHERE ch.`parent_id` = 0 AND cp.`deleted` = 0 AND pp.`deleted` = 0;

-- ---------------------------------------------------------------------------
-- 5. 角色-权限：按 role_code + permission_code 双码映射
-- ---------------------------------------------------------------------------
INSERT IGNORE INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT DISTINCT mr.`id`, mp.`id`
FROM `ssm_cms_c`.`sys_role_permission` crp
    JOIN `ssm_cms_c`.`sys_role` cr       ON cr.`id` = crp.`role_id`        AND cr.`deleted` = 0
    JOIN `ssm_cms_c`.`sys_permission` cp ON cp.`id` = crp.`permission_id`  AND cp.`deleted` = 0
    JOIN `sys_role` mr                   ON mr.`role_code` = cr.`role_code` AND mr.`deleted` = 0
    JOIN `sys_permission` mp             ON mp.`permission_code` = cp.`permission_code` AND mp.`deleted` = 0
WHERE crp.`deleted` = 0
  -- 注意：这一步【不按域过滤】。角色-权限按 permission_code 映射，
  -- 主工程库里已经有的文章/分类域权限码会被正常映射上（审核员得有 article:audit 这类码才有活干）；
  -- 模块里那些主工程没有的码（如 article:list）不存在就自然 JOIN 不上，不会凭空造权限。
  AND NOT EXISTS (SELECT 1 FROM `sys_role_permission` x
                  WHERE x.`role_id` = mr.`id` AND x.`permission_id` = mp.`id` AND x.`deleted` = 0);

-- ---------------------------------------------------------------------------
-- 6. 用户：补两个演示账号（auditor / viewer），主工程已有的 admin/chief/editor/author 不动
--    口令沿用模块工程口径：123456（BCrypt 密文照搬，仓库里不出现明文）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user` (`username`, `password`, `nickname`, `phone`, `email`, `dept_id`, `status`, `create_by`)
SELECT c.`username`, c.`password`, c.`nickname`, c.`phone`, c.`email`, c.`dept_id`, c.`status`, 0
FROM `ssm_cms_c`.`sys_user` c
WHERE c.`deleted` = 0
  AND c.`username` IN ('auditor', 'viewer')
  AND NOT EXISTS (SELECT 1 FROM `sys_user` m WHERE m.`username` = c.`username` AND m.`deleted` = 0);

-- 已有账号补上部门归属（数据权限要在有 dept_id 的前提下才有意义）
UPDATE `sys_user` m
    JOIN `ssm_cms_c`.`sys_user` c ON c.`username` = m.`username` AND c.`deleted` = 0
SET m.`dept_id` = c.`dept_id`
WHERE m.`deleted` = 0 AND (m.`dept_id` IS NULL OR m.`dept_id` = 0);

-- ---------------------------------------------------------------------------
-- 7. 用户-角色：给新补的两个账号绑角色（同样按 username + role_code 映射）
-- ---------------------------------------------------------------------------
INSERT INTO `sys_user_role` (`user_id`, `role_id`)
SELECT mu.`id`, mr.`id`
FROM `ssm_cms_c`.`sys_user` cu
    JOIN `ssm_cms_c`.`sys_user_role` cur ON cur.`user_id` = cu.`id`      AND cur.`deleted` = 0
    JOIN `ssm_cms_c`.`sys_role` cr      ON cr.`id` = cur.`role_id`       AND cr.`deleted` = 0
    JOIN `sys_user` mu                  ON mu.`username` = cu.`username` AND mu.`deleted` = 0
    JOIN `sys_role` mr                  ON mr.`role_code` = cr.`role_code` AND mr.`deleted` = 0
WHERE cu.`deleted` = 0 AND cu.`username` IN ('auditor', 'viewer')
  AND NOT EXISTS (SELECT 1 FROM `sys_user_role` x
                  WHERE x.`user_id` = mu.`id` AND x.`role_id` = mr.`id` AND x.`deleted` = 0);

-- ---------------------------------------------------------------------------
-- 7.5 权限码口径对齐（两套命名之间的映射）
--
-- 模块工程的矩阵用的是一套命名（article:list / category:add / tag:edit …），
-- 主工程成员A/B/D 的接口用的是另一套（article:view / category:manage …）。
-- 合并后只按 permission_code 精确映射的话，像 viewer 这样的角色会出现
-- "能登录、但一篇文章都读不了"——因为 article:list 在主工程里根本不存在。
--
-- 所以这里补一张映射表，把模块矩阵里的意图落到主工程实际校验的权限码上。
-- 只补"主工程确实存在"的目标码，不存在的目标码自然 JOIN 不上（不会凭空造权限）。
-- ---------------------------------------------------------------------------
INSERT IGNORE INTO `sys_role_permission` (`role_id`, `permission_id`)
SELECT DISTINCT mr.`id`, mp.`id`
FROM `ssm_cms_c`.`sys_role_permission` crp
    JOIN `ssm_cms_c`.`sys_role` cr       ON cr.`id` = crp.`role_id`        AND cr.`deleted` = 0
    JOIN `ssm_cms_c`.`sys_permission` cp ON cp.`id` = crp.`permission_id`  AND cp.`deleted` = 0
    JOIN (
        SELECT 'article:list'     AS src, 'article:view'     AS dst
        UNION ALL SELECT 'article:add',     'article:create'
        UNION ALL SELECT 'article:edit',    'article:update'
        UNION ALL SELECT 'article:delete',  'article:delete'
        UNION ALL SELECT 'article:submit',  'article:submit'
        UNION ALL SELECT 'article:audit',   'article:audit'
        UNION ALL SELECT 'article:publish', 'article:publish'
        UNION ALL SELECT 'article:withdraw','article:withdraw'
        UNION ALL SELECT 'article:offline', 'article:manage'
        UNION ALL SELECT 'article:archive', 'article:manage'
        UNION ALL SELECT 'category:list',   'category:view'
        UNION ALL SELECT 'category:add',    'category:manage'
        UNION ALL SELECT 'category:edit',   'category:manage'
        UNION ALL SELECT 'category:delete', 'category:manage'
        UNION ALL SELECT 'category:audit',  'category:audit'
        UNION ALL SELECT 'tag:list',        'category:view'
        UNION ALL SELECT 'tag:add',         'category:manage'
        UNION ALL SELECT 'tag:edit',        'category:manage'
        UNION ALL SELECT 'tag:delete',      'category:manage'
        UNION ALL SELECT 'log:list',        'log:view'
        UNION ALL SELECT 'report:list',     'report:view'
        UNION ALL SELECT 'report:export',   'report:export'
    ) m ON m.src = cp.`permission_code`
    JOIN `sys_role` mr                   ON mr.`role_code` = cr.`role_code`   AND mr.`deleted` = 0
    JOIN `sys_permission` mp             ON mp.`permission_code` = m.dst     AND mp.`deleted` = 0
WHERE crp.`deleted` = 0
  AND NOT EXISTS (SELECT 1 FROM `sys_role_permission` x
                  WHERE x.`role_id` = mr.`id` AND x.`permission_id` = mp.`id` AND x.`deleted` = 0);
-- ---------------------------------------------------------------------------
-- 8. 可选：把 4 个老账号的口令也改成模块工程的 123456
--    默认注释掉——主工程的部署文档里写的是另一套口令，擅自改会让别人登不上。
--    只在"用模块工程的冒烟脚本 / 集成测试打这个库"时才临时打开。
-- ---------------------------------------------------------------------------
-- UPDATE `sys_user` m
--     JOIN `ssm_cms_c`.`sys_user` c ON c.`username` = m.`username` AND c.`deleted` = 0
-- SET m.`password` = c.`password`
-- WHERE m.`deleted` = 0 AND m.`username` IN ('admin', 'chief', 'editor', 'author');

-- ---------------------------------------------------------------------------
-- 9. 自检（返回的数量应与模块工程口径一致：71 个权限点 / 6 个角色 / 6 个部门）
-- ---------------------------------------------------------------------------
-- SELECT COUNT(*) AS perm_total        FROM `sys_permission`    WHERE `deleted` = 0;
-- SELECT COUNT(*) AS role_total        FROM `sys_role`          WHERE `deleted` = 0;
-- SELECT COUNT(*) AS dept_total        FROM `sys_dept`          WHERE `deleted` = 0;
-- SELECT COUNT(*) AS role_perm_total   FROM `sys_role_permission` WHERE `deleted` = 0;
-- SELECT COUNT(*) AS user_total        FROM `sys_user`          WHERE `deleted` = 0;
-- SELECT COUNT(*) AS perm_with_parent  FROM `sys_permission`
--   WHERE `parent_id` > 0 AND `deleted` = 0;
