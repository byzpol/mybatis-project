import { get, post, put, del, default as request } from '@/api/request'

/**
 * 申请审批 + 异步导出任务 接口（成员C：业务域三）
 *
 * 契约来源：`docs/接口文档.md` §6（审批）与 §8之二（导出任务）。
 *
 * 状态口径（别记错，前端按这个渲染标签）：
 *   工单 0 已申请 / 1 审批中 / 2 已通过 / 3 已驳回 / 4 已撤销
 *   导出 0 排队 / 1 执行中 / 2 成功 / 3 失败 / 4 已过期
 *   工单类型 1 角色申请 / 2 权限变更 / 3 权限回收 / 4 临时授权
 *
 * ⚠️ 时间字段格式是 **yyyy-MM-dd HH:mm:ss**（后端 JacksonConfig 统一配置）。
 *    传 ISO-8601（带 T 的那种）会被 400「请求体格式不正确」挡回来 ——
 *    这一点和很多前端库默认的 toISOString() 正好相反，必须手工格式化。
 */

// ---------------------------------------------------------------------------
// 提交申请
// ---------------------------------------------------------------------------

/**
 * 角色申请
 * @param {{applyType:1,targetRoleId?:number,roleIds?:number[],reason:string}} data
 * ⚠️ 目标角色不能是 ROLE_ADMIN（后端 13010），也不能是自己已经拥有的角色（400）。
 *    同一类型同时只能有一条待处理工单，再提交是 13014。
 */
export function submitRoleApply(data) {
  return post('/applies/role', { applyType: 1, ...data })
}

/** 权限变更（给某个角色设定最终权限清单） */
export function submitPermissionApply(data) {
  return post('/applies/permission', { applyType: 2, ...data })
}

/** 权限回收（把某个用户的某个角色收掉） */
export function submitRecoverApply(data) {
  return post('/applies/recover', { applyType: 3, ...data })
}

/**
 * 临时授权
 * @param {{applyType:4,targetRoleId:number,startTime:string,endTime:string,reason:string}} data
 * 有效期必须在 10 秒 ~ 90 天之间（后端 TemporaryGrantPolicy），到期由定时任务自动回收。
 */
export function submitTemporaryApply(data) {
  return post('/applies/temporary', { applyType: 4, ...data })
}

// ---------------------------------------------------------------------------
// 查询
// ---------------------------------------------------------------------------

/**
 * 工单分页。ApplyQueryDTO 支持：applyNo / applyType / status / applicantId /
 * targetUserId / onlyMine / onlyTodo，加 page / size / sortField / sortOrder。
 * 权限不同看到的面不一样：admin 看全部；普通用户用 onlyMine 只看自己的。
 */
export function pageApplies(params) {
  return get('/applies', params)
}

/** 我的申请（等价于 pageApplies({onlyMine:true})，后端专门开了口子） */
export function myApplies(params) {
  return get('/applies/my', params)
}

/** 待我审批（需要 system:apply:audit，只有超管有） */
export function todoApplies(params) {
  return get('/applies/todo', params)
}

export function getApply(id) {
  return get(`/applies/${id}`)
}

/** 工单时间线（提交 / 领取 / 审批 / 系统回收 每步一条） */
export function getApplyTimeline(id) {
  return get(`/applies/${id}/timeline`)
}

/** 统计：各状态数量 + 通过率 */
export function applyStats() {
  return get('/applies/stats')
}

// ---------------------------------------------------------------------------
// 动作
// ---------------------------------------------------------------------------

/** 领取工单（不领取也能直接审，领取只是标记"我在办"） */
export function claimApply(id) {
  return put(`/applies/${id}/claim`)
}

/**
 * 审批
 * @param {number} id
 * @param {{pass:boolean, opinion?:string}} data
 * ⚠️ 驳回必须带 opinion（13013）；已处理的工单再批是 13012；
 *    批自己提的工单是 13023；带 ROLE_ADMIN 的历史工单是 13010。
 */
export function auditApply(id, data) {
  return put(`/applies/${id}/audit`, data)
}

/** 申请人撤销（只有待处理状态可撤） */
export function cancelApply(id) {
  return put(`/applies/${id}/cancel`)
}

// ---------------------------------------------------------------------------
// 异步导出任务中心
// ---------------------------------------------------------------------------

/**
 * 提交导出任务
 * @param {{taskType:1|2, taskName?:string, params?:object}} data
 *        taskType：1 用户导出（要 system:user:export）、2 操作日志导出（要 system:log:list）
 * 返回任务号（如 EX202611250001），导出在后台线程做，前端轮询列表拿进度。
 */
export function submitExportTask(data) {
  return post('/export-tasks', data)
}

/** 任务分页。onlyMine 默认 true（只能看自己的，超管可看全部） */
export function pageExportTasks(params) {
  return get('/export-tasks', params)
}

export function getExportTask(id) {
  return get(`/export-tasks/${id}`)
}

/** 删除任务（同时删磁盘文件） */
export function deleteExportTask(id) {
  return del(`/export-tasks/${id}`)
}

/** 清理过期任务 + 孤儿文件（运维手动触发，定时任务 30 分钟一轮） */
export function cleanupExportTasks() {
  return post('/export-tasks/cleanup')
}

/**
 * 下载导出文件。
 *
 * ⚠️ 失败时后端返回的是 **401/403/400 + JSON**（不是"HTTP 200 + 业务码"）——
 *    下载类接口必须用非 2xx 表达失败，否则浏览器会把错误 JSON 存成 .csv。
 *    这里 silent + 自己读 blob 里的 message，才能把"文件已过期/不是你的任务"提示清楚。
 */
export function downloadExportTask(id) {
  return request.get(`/export-tasks/${id}/download`, {
    responseType: 'blob',
    silent: true,
    showLoading: false,
    timeout: 60000
  })
}
