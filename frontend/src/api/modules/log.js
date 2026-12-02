import { get, post } from '@/api/request'

/**
 * 成员D：日志域接口
 * 后端：LogController（/api/v1/logs）
 */

/** 操作日志分页查询，权限 log:view */
export function pageOperLogs(params) {
  return get('/logs/oper', params)
}

/** 登录日志分页查询，权限 log:view */
export function pageLoginLogs(params) {
  return get('/logs/login', params)
}

/** 日志统计概览，权限 log:view；recentDays 默认 7，范围 1~90 */
export function getLogStats(recentDays = 7) {
  return get('/logs/stats', { recentDays })
}

/** 手动归档操作日志，权限 log:archive */
export function archiveLogs(data) {
  return post('/logs/archive', data)
}
