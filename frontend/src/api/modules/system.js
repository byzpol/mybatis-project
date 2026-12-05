import { get, post, put, del, default as request } from '@/api/request'

/**
 * 用户 / 角色 / 权限 / 部门 接口（成员C：业务域三）
 *
 * 契约来源：`docs/接口文档.md`（80 个端点）。字段名逐个对着后端 DTO/VO 核过，不是猜的：
 *   · UserVO   = id / username / nickname / phone / email / deptId / deptName / status /
 *                roleNames / roleIds / lastLoginTime / createTime
 *   · RoleVO   = id / roleCode / roleName / description / dataScope / dataScopeDesc / sort /
 *                status / userCount / permissionCount / createTime
 *   · DeptVO   = id / parentId / ancestors / deptName / orderNum / leader / phone / email /
 *                status / userCount / children
 *
 * ⚠️ 两个容易写错、写错了还不报错的点（联调时踩过）：
 *   ① 分页参数是 **page / size**，不是 pageNum / pageSize。传错不会报错，
 *      后端按默认值 page=1&size=10 返回 —— 表现为"翻页没反应""筛选条件看起来没生效"。
 *   ② 用户列表的搜索字段是 **username / nickname / phone / status / deptId / roleId**，
 *      没有 keyword / searchKey 这类聚合字段。传了同样会被静默忽略。
 */

// ---------------------------------------------------------------------------
// 用户
// ---------------------------------------------------------------------------

/** 分页查询用户。受数据权限约束：admin 全部、chief 本部门及以下、viewer 仅本人 */
export function pageUsers(params) {
  return get('/users', params)
}

/** 用户详情（含 roleIds / roleNames） */
export function getUser(id) {
  return get(`/users/${id}`)
}

/** 用户下拉（审批、分配角色弹窗用），只返回 id/username/nickname/deptId */
export function userOptions(params) {
  return get('/users/options', params)
}

/**
 * 新建用户
 * @param {{username:string,password:string,nickname:string,phone?:string,email?:string,
 *          deptId?:number,status?:number,roleIds?:number[]}} data
 * ⚠️ password 要过后端口令强度策略（8~32 位、含字母与数字、不含弱口令片段/用户名），
 *    策略不满足返回 13026，前端表单提示要照抄后端 message，别自己编一套规则。
 */
export function createUser(data) {
  return post('/users', data)
}

/** 修改用户（不含用户名与口令，这两项有独立接口） */
export function updateUser(id, data) {
  return put(`/users/${id}`, data)
}

/** 启用 / 停用。status：1=正常 0=禁用 */
export function changeUserStatus(id, status) {
  return put(`/users/${id}/status`, { status })
}

/** 管理员重置口令 */
export function resetUserPassword(id, newPassword) {
  return put(`/users/${id}/password`, { newPassword })
}

/** 分配角色（全量覆盖：传最终清单） */
export function assignUserRoles(id, roleIds) {
  return put(`/users/${id}/roles`, { roleIds })
}

/** 用户已拥有的角色 ID 列表 */
export function getUserRoleIds(id) {
  return get(`/users/${id}/roles`)
}

/** 逻辑删除。用户名会被改名成 原名_del_<id>，所以之后可以用同名重建账号 */
export function deleteUser(id) {
  return del(`/users/${id}`)
}

/**
 * 导出用户 CSV。
 * responseType: 'blob' 时必须同时给 silent —— 下载失败后端返回的是 401/403/400 + JSON，
 * 拦截器会把 JSON 当业务错误弹提示没问题，但这里我们自己在页面里 catch 并用 blob 读 message，
 * 所以让拦截器闭嘴，避免"文件不存在"这种预期内的 400 也弹红条。
 */
export function exportUsers(params) {
  return request.get('/users/export', {
    params,
    responseType: 'blob',
    silent: true
  })
}

/**
 * 批量导入（CSV 文本，不是 multipart 文件上传）。
 *
 * ⚠️ Content-Type 必须显式 'text/csv'。request.js 的请求拦截器原本对 POST 一律写死
 *    application/json，这里传 headers 覆盖（request.js 已改成"已有 Content-Type 就不覆盖"）。
 * 行数上限 500；返回 { total, success, failed, errors:[{line,username,reason}] }。
 * 500 行约 35 秒（逐行过口令策略 + BCrypt），所以 timeout 单独放宽。
 */
export function importUsers(csvText) {
  return request.post('/users/import', csvText, {
    headers: { 'Content-Type': 'text/csv; charset=utf-8' },
    timeout: 180000,
    showLoading: true
  })
}

// ---------------------------------------------------------------------------
// 角色
// ---------------------------------------------------------------------------

/** 分页查询角色 */
export function pageRoles(params) {
  return get('/roles', params)
}

/** 全部角色（不分页，给下拉与授权面板用） */
export function allRoles() {
  return get('/roles/all')
}

export function getRole(id) {
  return get(`/roles/${id}`)
}

/**
 * 新建角色
 * ⚠️ roleCode 规则：^ROLE_[A-Z_]{2,30}$ —— 只能大写字母和下划线，**不能有数字**。
 *    写成 ROLE_TEST1 会被 400 拦在参数校验层。
 */
export function createRole(data) {
  return post('/roles', data)
}

export function updateRole(id, data) {
  return put(`/roles/${id}`, data)
}

export function changeRoleStatus(id, status) {
  return put(`/roles/${id}/status`, { status })
}

/** 删除角色。有用户持有 → 13006；内置角色 → 13021 */
export function deleteRole(id) {
  return del(`/roles/${id}`)
}

/** 角色已授权的权限 ID 数组（授权面板回填） */
export function getRolePermissionIds(id) {
  return get(`/roles/${id}/permissions`)
}

/** 角色授权（全量覆盖），返回变更摘要文本 */
export function grantRolePermissions(id, permissionIds) {
  return put(`/roles/${id}/permissions`, { permissionIds })
}

/** 数据范围：1 全部 / 2 自定义 / 3 本部门 / 4 本部门及以下 / 5 仅本人 */
export function changeRoleDataScope(id, dataScope) {
  return put(`/roles/${id}/data-scope`, { dataScope })
}

/** 该角色下的用户列表 */
export function getRoleUsers(id) {
  return get(`/roles/${id}/users`)
}

// ---------------------------------------------------------------------------
// 权限点
// ---------------------------------------------------------------------------

/**
 * 权限点列表（**不分页，返回数组**）。
 * ListQueryDTO 只支持 keyword / permType 两个过滤条件。
 */
export function listPermissions(params) {
  return get('/permissions', params)
}

/** 权限树（父子结构，权限管理页用它） */
export function permissionTree(params) {
  return get('/permissions/tree', params)
}

/** 菜单树（只含 1=菜单 级，前端渲染侧边栏用） */
export function menuTree() {
  return get('/permissions/menu-tree')
}

/** 角色 × 权限矩阵 */
export function permissionMatrix() {
  return get('/permissions/matrix')
}

export function getPermission(id) {
  return get(`/permissions/${id}`)
}

/**
 * 新建权限点
 * ⚠️ permissionCode 规则：^[a-z][a-z0-9]*(:[a-z][a-zA-Z0-9]*){1,3}$
 *    —— 每段必须**小写字母开头**，写成 qa:menu:123 会被 400。
 */
export function createPermission(data) {
  return post('/permissions', data)
}

export function updatePermission(id, data) {
  return put(`/permissions/${id}`, data)
}

/** 有子节点 → 13020；被角色引用 → 10004；内置 → 13021 */
export function deletePermission(id) {
  return del(`/permissions/${id}`)
}

// ---------------------------------------------------------------------------
// 部门
// ---------------------------------------------------------------------------

/** 部门列表（不分页，返回数组） */
export function listDepts(params) {
  return get('/depts', params)
}

/** 部门树（带 children） */
export function deptTree(params) {
  return get('/depts/tree', params)
}

/** 新建部门。parentId 传 0 就是一级部门 */
export function createDept(data) {
  return post('/depts', data)
}

export function updateDept(id, data) {
  return put(`/depts/${id}`, data)
}

/** 有子部门 → 13016；有用户 → 13017；同级重名 → 13018 */
export function deleteDept(id) {
  return del(`/depts/${id}`)
}

// ---------------------------------------------------------------------------
// 字典
// ---------------------------------------------------------------------------

/**
 * 码值字典，一次拿全：
 * { dataScopes, permTypes, applyTypes, applyStatuses, operTypes, enableStatuses, loginStatuses }
 * 每项形如 [{ code, label }]。
 *
 * 为什么不把这些常量写死在前端：后端加了一种工单类型或数据范围，
 * 前端不用跟着发版；也避免"下拉里少了选项"这种前后端各维护一份的老问题。
 */
export function getDicts() {
  return get('/system/dicts', null, { showLoading: false })
}
