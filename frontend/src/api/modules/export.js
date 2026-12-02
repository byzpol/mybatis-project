import { del, get, post } from '@/api/request'

/**
 * 成员D：异步导出任务接口
 * 后端：ExportTaskController（/api/v1/export-tasks）
 */

/** 提交导出任务：{ taskType: 1 用户 / 2 操作日志, taskName, params } */
export function submitExportTask(data) {
  return post('/export-tasks', data)
}

/** 我的任务分页；onlyMine=false 时超管可看全部。config 可传 { showLoading: false } 做静默轮询 */
export function pageExportTasks(params, config = {}) {
  return get('/export-tasks', params, config)
}

/** 任务详情（轮询进度用） */
export function getExportTask(id) {
  return get(`/export-tasks/${id}`)
}

/** 删除任务（同时删文件） */
export function deleteExportTask(id) {
  return del(`/export-tasks/${id}`)
}

/** 手动清理过期文件，权限 system:export:manage */
export function cleanupExportTasks() {
  return post('/export-tasks/cleanup')
}

/** 下载地址：带应用 base，开发/部署都能用 */
export function exportDownloadUrl(id) {
  return `${import.meta.env.BASE_URL}api/v1/export-tasks/${id}/download`
}
