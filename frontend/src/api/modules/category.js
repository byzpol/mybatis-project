import { get, post, put, del } from '@/api/request'

/**
 * 分类 / 标签 / 分类审批 接口（成员B 业务域，前端由成员C 按后端契约补页面）
 *
 * 契约来源：`CategoryController` / `TagController` / `CategoryAuditController` 的
 * 实际方法签名与 VO 字段（不是猜的）：
 *   CategoryVO     = id / parentId / categoryCode / categoryName / level / sortNo /
 *                    description / status / statusDesc / statusColor / isLeaf /
 *                    articleCount / createTime / updateTime
 *   CategoryTreeVO = CategoryVO + children
 *   TagVO          = id / tagName / useCount / status / statusDesc / realUseCount /
 *                    createTime / updateTime
 *   CategoryAuditLogVO = id / categoryId / categoryName / changeType / changeTypeDesc /
 *                    applicantId / applicantName / approverId / approverName /
 *                    auditResult / auditResultDesc / auditOpinion / applyTime / auditTime
 *
 * ⚠️ 分类的"状态变更"不是直接改 status，而是**提交一条审批**：
 *    POST /categories/status  body = { id, changeType }，changeType 由后端
 *    CategoryChangeTypeEnum 定义（提交初审/启用/停用/下架/归档…），审批通过才真正生效。
 *    所以页面上不能写"启用/停用"两个按钮直接改状态，必须走提交审批。
 */

// ---------------------------------------------------------------------------
// 分类
// ---------------------------------------------------------------------------

/** 分页查分类。CategoryQueryDTO：categoryName / categoryCode / parentId / status / isLeaf */
export function pageCategories(params) {
  return get('/categories', params)
}

/** 分类树（带 children，页面主体用它） */
export function categoryTree() {
  return get('/categories/tree')
}

/** 某个父级下的直接子分类 */
export function listChildren(params) {
  return get('/categories/children', params)
}

/** 以某个节点为根的子树 */
export function categorySubtree(rootId) {
  return get(`/categories/subtree/${rootId}`)
}

export function getCategory(id) {
  return get(`/categories/${id}`)
}

/** 按名字/编码搜索（下拉用） */
export function searchCategories(params) {
  return get('/categories/search', params)
}

/** 新建分类。CategorySaveDTO：categoryCode / categoryName / parentId / sortNo / description */
export function createCategory(data) {
  return post('/categories', data)
}

export function updateCategory(id, data) {
  return put(`/categories/${id}`, data)
}

/**
 * 提交分类状态变更（走审批）
 * @param {{id:number, changeType:number}} data
 * @returns 提交后进入待审批，审批通过才生效
 */
export function submitCategoryStatus(data) {
  return post('/categories/status', data)
}

/** 批量排序：body 是 [{id, sortNo}] */
export function batchSortCategories(items) {
  return put('/categories/sort', items)
}

/** 删除分类。有子分类 / 有文章时后端会拒（分类域自己的错误码） */
export function deleteCategory(id) {
  return del(`/categories/${id}`)
}

// ---------------------------------------------------------------------------
// 标签
// ---------------------------------------------------------------------------

/** 分页查标签。TagQueryDTO：tagName / status */
export function pageTags(params) {
  return get('/tags', params)
}

export function getTag(id) {
  return get(`/tags/${id}`)
}

/** 某篇文章已绑定的标签 */
export function listArticleTags(articleId) {
  return get(`/tags/articles/${articleId}`)
}

/** 新建标签（同名会拒） */
export function createTag(data) {
  return post('/tags', data)
}

export function updateTag(id, data) {
  return put(`/tags/${id}`, data)
}

/** 给文章全量覆盖绑定标签：body = { tagIds: [...] } */
export function bindArticleTags(articleId, tagIds) {
  return put(`/tags/articles/${articleId}`, { tagIds })
}

/** 标签启停：body = { id, status } */
export function changeTagStatus(id, status) {
  return put('/tags/status', { id, status })
}

/** 删除标签。仍被文章使用时后端会拒 */
export function deleteTag(id) {
  return del(`/tags/${id}`)
}

// ---------------------------------------------------------------------------
// 分类审批（B 域自己的审批流）
// ---------------------------------------------------------------------------

/** 待审批列表（需要 category:audit） */
export function pendingCategoryAudits(params) {
  return get('/category-audits/pending', params)
}

/** 审批历史 */
export function categoryAuditHistory(params) {
  return get('/category-audits/history', params)
}

/** 通过：body = { logId, opinion } */
export function approveCategoryAudit(data) {
  return post('/category-audits/approve', data)
}

/** 驳回：body = { logId, opinion } */
export function rejectCategoryAudit(data) {
  return post('/category-audits/reject', data)
}
