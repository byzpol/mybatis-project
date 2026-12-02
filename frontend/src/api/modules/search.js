import { get, post } from '@/api/request'

/**
 * 成员D：文章检索接口
 * 后端：SearchController（/api/v1/search）
 */

/**
 * 多条件检索文章
 * @param {Object} params keyword / categoryId / tagIds / beginTime / endTime /
 *                       status / sort(publish_time|heat) / pageNum / pageSize
 */
export function searchArticles(params) {
  return get('/search/article', params)
}

/** 全量重建检索索引，权限 system:cache:manage */
export function rebuildSearchIndex() {
  return post('/search/rebuild')
}
