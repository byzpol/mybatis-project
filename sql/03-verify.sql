-- ============================================================================
--  CMS 四域合一 V2 · 建库自检
--  用法：mysql -u root -p cms_db < sql/03-verify.sql
--  每一项都带"预期值"，跑完逐行比对，红色即为不符
-- ============================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------------------
--  A. 表数量与清单（预期 21 张）
-- ---------------------------------------------------------------------------
SELECT '=== A1. 表清单（预期 21 行） ===' AS `检查项`;
SELECT TABLE_NAME AS `表名`, TABLE_COMMENT AS `说明`, TABLE_ROWS AS `行数约`
FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE()
ORDER BY TABLE_NAME;

SELECT '=== A2. 表数量（预期 21） ===' AS `检查项`;
SELECT COUNT(*) AS `实际数量`,
       IF(COUNT(*) = 21, 'PASS', 'FAIL') AS `结论`
FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE();

-- 缺表会被列出来（预期：空结果集）
SELECT '=== A3. 缺失的表（预期：空） ===' AS `检查项`;
SELECT t.name AS `缺失表`
FROM (
  SELECT 'sys_dept' AS name UNION ALL SELECT 'sys_user' UNION ALL SELECT 'sys_role'
  UNION ALL SELECT 'sys_permission' UNION ALL SELECT 'sys_user_role'
  UNION ALL SELECT 'sys_role_permission' UNION ALL SELECT 'sys_apply_approval'
  UNION ALL SELECT 'sys_apply_approval_log' UNION ALL SELECT 'sys_export_task'
  UNION ALL SELECT 'cms_category' UNION ALL SELECT 'cms_category_audit_log'
  UNION ALL SELECT 'cms_tag' UNION ALL SELECT 'cms_article_tag'
  UNION ALL SELECT 'cms_article' UNION ALL SELECT 'cms_article_audit_log'
  UNION ALL SELECT 'cms_article_version'
  UNION ALL SELECT 'sys_oper_log' UNION ALL SELECT 'sys_oper_log_history'
  UNION ALL SELECT 'sys_login_log' UNION ALL SELECT 'cms_article_index'
  UNION ALL SELECT 'sys_report'
) t
LEFT JOIN information_schema.TABLES tt
       ON tt.TABLE_SCHEMA = DATABASE() AND tt.TABLE_NAME = t.name
WHERE tt.TABLE_NAME IS NULL;

-- ---------------------------------------------------------------------------
--  B. "同名不同构"五张表的关键列（这是本次合并最容易错的地方）
-- ---------------------------------------------------------------------------
SELECT '=== B1. cms_category 必须有 category_code / sort_no / is_leaf，不能有 sort / audit_status ===' AS `检查项`;
SELECT COLUMN_NAME AS `列名`, COLUMN_TYPE AS `类型`, COLUMN_COMMENT AS `注释`
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cms_category'
ORDER BY ORDINAL_POSITION;

SELECT '=== B2. cms_category 残留旧列检查（预期 0） ===' AS `检查项`;
SELECT COUNT(*) AS `旧列数量`, IF(COUNT(*) = 0, 'PASS', 'FAIL：有 A 的旧列') AS `结论`
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cms_category'
  AND COLUMN_NAME IN ('sort', 'audit_status', 'path');

SELECT '=== B3. sys_oper_log 关键列（user_id / action / result_status / oper_desc / log_state） ===' AS `检查项`;
SELECT COLUMN_NAME AS `列名`, COLUMN_TYPE AS `类型`
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_oper_log'
  AND COLUMN_NAME IN ('user_id','action','oper_desc','result_status','log_state','rule_code','alert_level','auditor_id','close_time','response_result')
ORDER BY COLUMN_NAME;

SELECT '=== B4. sys_oper_log 残留旧列检查（预期 0） ===' AS `检查项`;
SELECT COUNT(*) AS `旧列数量`, IF(COUNT(*) = 0, 'PASS', 'FAIL：有 A 的旧列') AS `结论`
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_oper_log'
  AND COLUMN_NAME IN ('oper_type','request_url','request_param','oper_id','oper_name','oper_ip','cost_time','oper_time','status');

SELECT '=== B5. sys_login_log 关键列（user_agent / login_status / login_location，且不能有 login_ip） ===' AS `检查项`;
SELECT COLUMN_NAME AS `列名`, COLUMN_TYPE AS `类型`
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_login_log'
ORDER BY ORDINAL_POSITION;

SELECT '=== B6. cms_article_index 关键列（summary / tag_names / heat / index_status / keywords） ===' AS `检查项`;
SELECT COLUMN_NAME AS `列名`, COLUMN_TYPE AS `类型`
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cms_article_index'
ORDER BY ORDINAL_POSITION;

SELECT '=== B7. sys_report 必须是指标-值结构（stat_dim / metric_code），不能有 result_json ===' AS `检查项`;
SELECT COLUMN_NAME AS `列名`, COLUMN_TYPE AS `类型`
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_report'
ORDER BY ORDINAL_POSITION;

SELECT '=== B8. cms_article_tag 必须无唯一索引（否则解绑再绑会 1062） ===' AS `检查项`;
SELECT INDEX_NAME AS `索引名`, NON_UNIQUE AS `非唯一`
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cms_article_tag'
GROUP BY INDEX_NAME, NON_UNIQUE;

SELECT '=== B9. 结论：cms_article_tag / cms_tag 的业务唯一索引数（预期 0；PRIMARY 与普通索引都不计入） ===' AS `检查项`;
SELECT TABLE_NAME AS `表名`,
       COUNT(DISTINCT CASE WHEN NON_UNIQUE = 0 AND INDEX_NAME <> 'PRIMARY' THEN INDEX_NAME END) AS `业务唯一索引数`,
       COUNT(DISTINCT INDEX_NAME) AS `索引总数（含PRIMARY）`,
       IF(COUNT(DISTINCT CASE WHEN NON_UNIQUE = 0 AND INDEX_NAME <> 'PRIMARY' THEN INDEX_NAME END) = 0,
          'PASS', 'FAIL：有业务唯一索引，解绑再绑会 1062') AS `结论`
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('cms_article_tag','cms_tag')
GROUP BY TABLE_NAME;

-- ---------------------------------------------------------------------------
--  C. 种子数据行数
-- ---------------------------------------------------------------------------
SELECT '=== C. 种子数据（逐项对预期） ===' AS `检查项`;
SELECT 'sys_dept'        AS `表`, COUNT(*) AS `实际`, 5  AS `预期` FROM `sys_dept`
UNION ALL SELECT 'sys_user',        COUNT(*), 5  FROM `sys_user`
UNION ALL SELECT 'sys_role',        COUNT(*), 4  FROM `sys_role`
UNION ALL SELECT 'sys_permission',  COUNT(*), 53 FROM `sys_permission`
UNION ALL SELECT 'sys_user_role',   COUNT(*), 5  FROM `sys_user_role`
UNION ALL SELECT 'sys_role_permission', COUNT(*), 89 FROM `sys_role_permission`
UNION ALL SELECT 'cms_category',    COUNT(*), 10 FROM `cms_category`
UNION ALL SELECT 'cms_tag',         COUNT(*), 10 FROM `cms_tag`
UNION ALL SELECT 'cms_article',     COUNT(*), 20 FROM `cms_article`
UNION ALL SELECT 'cms_article_tag', COUNT(*), 16 FROM `cms_article_tag`
UNION ALL SELECT 'cms_article_version', COUNT(*), 10 FROM `cms_article_version`
UNION ALL SELECT 'cms_article_audit_log', COUNT(*), 12 FROM `cms_article_audit_log`
UNION ALL SELECT 'cms_article_index', COUNT(*), 3 FROM `cms_article_index`
UNION ALL SELECT 'sys_apply_approval', COUNT(*), 1 FROM `sys_apply_approval`
UNION ALL SELECT 'sys_oper_log',    COUNT(*), 5  FROM `sys_oper_log`
UNION ALL SELECT 'sys_login_log',   COUNT(*), 8  FROM `sys_login_log`
UNION ALL SELECT 'sys_report',      COUNT(*), 10 FROM `sys_report`;

-- ---------------------------------------------------------------------------
--  D. 文章 10 态覆盖（预期 10 行，每态至少 1 篇）
-- ---------------------------------------------------------------------------
SELECT '=== D. 文章状态覆盖（预期 10 个状态各 ≥1） ===' AS `检查项`;
SELECT `status` AS `状态码`, COUNT(*) AS `篇数` FROM `cms_article` GROUP BY `status` ORDER BY `status`;

SELECT '=== D2. 状态数（预期 10） ===' AS `检查项`;
SELECT COUNT(DISTINCT `status`) AS `实际状态数`,
       IF(COUNT(DISTINCT `status`) = 10, 'PASS', 'FAIL') AS `结论`
FROM `cms_article`;

-- ---------------------------------------------------------------------------
--  E. 权限口径：EDITOR 必须能审文章、AUTHOR 必须进不了用户管理
-- ---------------------------------------------------------------------------
SELECT '=== E1. ROLE_EDITOR 是否具备 article:audit（预期 1） ===' AS `检查项`;
SELECT COUNT(*) AS `实际`,
       IF(COUNT(*) = 1, 'PASS', 'FAIL：编辑审不了文章') AS `结论`
FROM `sys_role_permission` rp
JOIN `sys_permission` p ON p.id = rp.permission_id
WHERE rp.role_id = 2 AND p.permission_code = 'article:audit' AND rp.deleted = 0;

SELECT '=== E2. ROLE_AUTHOR 是否误授了用户/角色/权限管理（预期 0） ===' AS `检查项`;
SELECT COUNT(*) AS `实际`,
       IF(COUNT(*) = 0, 'PASS', 'FAIL：越权演示会失效') AS `结论`
FROM `sys_role_permission` rp
JOIN `sys_permission` p ON p.id = rp.permission_id
WHERE rp.role_id = 1 AND rp.deleted = 0
  AND (p.permission_code LIKE 'system:user:%'
    OR p.permission_code LIKE 'system:role:%'
    OR p.permission_code LIKE 'system:perm:%');

SELECT '=== E3. ROLE_ADMIN 权限数（预期 53 = 全部） ===' AS `检查项`;
SELECT COUNT(*) AS `实际`,
       IF(COUNT(*) = 53, 'PASS', 'FAIL') AS `结论`
FROM `sys_role_permission` WHERE role_id = 4 AND deleted = 0;

SELECT '=== E4. 每个角色各拿到多少权限（分布检查） ===' AS `检查项`;
SELECT r.role_code AS `角色`, COUNT(rp.permission_id) AS `权限数`
FROM `sys_role` r
LEFT JOIN `sys_role_permission` rp ON rp.role_id = r.id AND rp.deleted = 0
GROUP BY r.id, r.role_code ORDER BY r.id;

-- ---------------------------------------------------------------------------
--  F. 外键式完整性（本项目不用物理外键，用这条查孤儿数据）
-- ---------------------------------------------------------------------------
SELECT '=== F1. 孤儿检查：文章引用了不存在的分类（预期 0） ===' AS `检查项`;
SELECT COUNT(*) AS `孤儿数`,
       IF(COUNT(*) = 0, 'PASS', 'FAIL') AS `结论`
FROM `cms_article` a
LEFT JOIN `cms_category` c ON c.id = a.category_id AND c.deleted = 0
WHERE a.category_id IS NOT NULL AND c.id IS NULL;

SELECT '=== F2. 孤儿检查：用户引用了不存在的部门（预期 0） ===' AS `检查项`;
SELECT COUNT(*) AS `孤儿数`,
       IF(COUNT(*) = 0, 'PASS', 'FAIL') AS `结论`
FROM `sys_user` u
LEFT JOIN `sys_dept` d ON d.id = u.dept_id AND d.deleted = 0
WHERE u.dept_id IS NOT NULL AND d.id IS NULL;

SELECT '=== F3. 孤儿检查：打标引用了不存在的标签（预期 0） ===' AS `检查项`;
SELECT COUNT(*) AS `孤儿数`,
       IF(COUNT(*) = 0, 'PASS', 'FAIL') AS `结论`
FROM `cms_article_tag` at
LEFT JOIN `cms_tag` t ON t.id = at.tag_id AND t.deleted = 0
WHERE at.deleted = 0 AND t.id IS NULL;

-- ---------------------------------------------------------------------------
--  G. 字符集与引擎（预期全部 utf8mb4 / InnoDB）
-- ---------------------------------------------------------------------------
SELECT '=== G. 非 utf8mb4 或非 InnoDB 的表（预期：空） ===' AS `检查项`;
SELECT TABLE_NAME AS `表名`, TABLE_COLLATION AS `排序规则`, ENGINE AS `引擎`
FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE()
  AND (TABLE_COLLATION NOT LIKE 'utf8mb4%' OR ENGINE <> 'InnoDB');

-- ---------------------------------------------------------------------------
--  H. 全文索引（cms_article_index 的 ngram 全文索引；MySQL 5.7+ 才有）
-- ---------------------------------------------------------------------------
SELECT '=== H. 全文索引（预期 1 条 ft_ai_title_summary） ===' AS `检查项`;
SELECT INDEX_NAME AS `索引名`, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) AS `列`
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cms_article_index' AND INDEX_TYPE = 'FULLTEXT'
GROUP BY INDEX_NAME;

-- ============================================================================
--  全部跑完：把上面每一项的"结论"列扫一遍，全是 PASS 才算建库通过
-- ============================================================================
