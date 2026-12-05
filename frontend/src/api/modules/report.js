import { get, post } from '@/api/request'

/**
 * 成员D：统计报表接口
 * 后端：ReportController（/api/v1/reports），权限 report:view
 */

/** 支持的统计维度清单 */
export function getReportTypes() {
  return get('/reports/types')
}

/** 实时统计概览 */
export function getReportOverview() {
  return get('/reports/overview')
}

/** 按维度重算指标；dim 为空表示四个维度全算 */
export function recalcReport(dim) {
  return post('/reports/recalc', undefined, { params: dim ? { dim } : {} })
}
