import { get, post } from '@/api/request'

/**
 * 成员D：审计告警接口
 * 后端：AuditController（/api/v1/audit），统一权限 audit:handle
 */

/** 告警列表：state 最低状态（2/3/4），level 最低等级（1/2/3），limit 最多 200 */
export function listAlerts(params) {
  return get('/audit/alert', params)
}

/** 手工扫描待判定日志，返回处理条数 */
export function scanAlerts() {
  return post('/audit/scan')
}

/** 认领告警：2 已告警 → 3 审计中 */
export function claimAlert(alertId) {
  return post('/audit/claim', { alertId })
}

/** 闭环告警：3 审计中 → 4 已闭环 */
export function closeAlert(alertId, auditResult) {
  return post('/audit/handle', { alertId, auditResult })
}
