import { get } from '@/api/request'

/**
 * 成员D前端：检索筛选项
 * 分类 / 标签接口属于成员B，但 D 的检索页需要它们做下拉选项，这里只做只读封装。
 */

/** 分类树 */
export function getCategoryTree() {
  return get('/categories/tree')
}

/** 标签列表（默认取前 100 个启用标签） */
export function listTags(params = { page: 1, size: 100, status: 1 }) {
  return get('/tags', params)
}
