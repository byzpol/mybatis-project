/**
 * 成员D前端：枚举映射
 * 与后端 LogStateEnum / ExportTaskStatus / OperType / ArticleStatus 的口径保持一致。
 */

/** 操作类型（sys_oper_log.action 存枚举名） */
export const OPER_TYPE_OPTIONS = [
  { value: 'CREATE', label: '新增' },
  { value: 'UPDATE', label: '修改' },
  { value: 'DELETE', label: '删除' },
  { value: 'AUDIT', label: '审核' },
  { value: 'PUBLISH', label: '发布' },
  { value: 'WITHDRAW', label: '撤回' },
  { value: 'OFFLINE', label: '下架' },
  { value: 'ARCHIVE', label: '归档' },
  { value: 'EXPORT', label: '导出' },
  { value: 'IMPORT', label: '导入' },
  { value: 'LOGIN', label: '登录' },
  { value: 'LOGOUT', label: '登出' },
  { value: 'OTHER', label: '其他' }
]

/** 操作日志审计状态（LogStateEnum） */
export const LOG_STATE_MAP = {
  0: { label: '已采集', type: 'info' },
  1: { label: '已匹配', type: 'warning' },
  2: { label: '已告警', type: 'danger' },
  3: { label: '审计中', type: 'warning' },
  4: { label: '已闭环', type: 'success' }
}

/** 告警等级 */
export const ALERT_LEVEL_MAP = {
  1: { label: '低', type: 'info' },
  2: { label: '中', type: 'warning' },
  3: { label: '高', type: 'danger' }
}

/** 导出任务状态（ExportTaskStatus） */
export const EXPORT_STATUS_MAP = {
  0: { label: '排队中', type: 'info' },
  1: { label: '执行中', type: 'warning' },
  2: { label: '成功', type: 'success' },
  3: { label: '失败', type: 'danger' },
  4: { label: '已过期', type: 'info' }
}

/** 登录结果：1 成功 / 2 失败（注意与操作日志的 1/0 不同） */
export const LOGIN_STATUS_OPTIONS = [
  { value: 1, label: '成功' },
  { value: 2, label: '失败' }
]

/** 操作日志结果：1 成功 / 0 失败 */
export const OPER_STATUS_OPTIONS = [
  { value: 1, label: '成功' },
  { value: 0, label: '失败' }
]

/** 文章状态（检索筛选用） */
export const ARTICLE_STATUS_OPTIONS = [
  { value: 0, label: '草稿' },
  { value: 1, label: '待编辑初审' },
  { value: 2, label: '待主编终审' },
  { value: 3, label: '审核通过' },
  { value: 4, label: '已驳回' },
  { value: 5, label: '已发布' },
  { value: 6, label: '定时发布中' },
  { value: 7, label: '已撤回' },
  { value: 8, label: '已下架' },
  { value: 9, label: '已归档' }
]

/** 统计维度（报表重算） */
export const REPORT_DIM_OPTIONS = [
  { value: 'content', label: '内容' },
  { value: 'audit', label: '审核' },
  { value: 'user', label: '用户' },
  { value: 'oper', label: '操作' }
]

export function metaOf(map, code, fallback = { label: '未知', type: 'info' }) {
  return map[String(code)] || fallback
}
