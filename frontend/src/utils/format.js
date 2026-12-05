/**
 * 成员D前端：通用格式化工具
 * 统一处理日期、耗时、文件大小与检索高亮，避免每个页面各写一套。
 */

/** 后端 LocalDateTime 通常序列化为 "2026-11-30 14:19:00"；兼容 ISO 的 T 分隔与数组形式 */
export function formatDateTime(value) {
  if (value === null || value === undefined || value === '') return '—'
  if (Array.isArray(value)) {
    const [y, m, d, h = 0, mi = 0, s = 0] = value
    return `${y}-${pad(m)}-${pad(d)} ${pad(h)}:${pad(mi)}:${pad(s)}`
  }
  const text = String(value).replace('T', ' ')
  return text.length > 19 ? text.slice(0, 19) : text
}

/** 只保留日期部分 */
export function formatDate(value) {
  const text = formatDateTime(value)
  return text === '—' ? text : text.slice(0, 10)
}

function pad(n) {
  return String(n).padStart(2, '0')
}

/** 毫秒 → 易读耗时 */
export function formatDuration(ms) {
  if (ms === null || ms === undefined || ms === '') return '—'
  const n = Number(ms)
  if (Number.isNaN(n)) return '—'
  if (n < 1000) return `${n} ms`
  if (n < 60_000) return `${(n / 1000).toFixed(2)} s`
  return `${Math.floor(n / 60_000)} min ${Math.round((n % 60_000) / 1000)} s`
}

/** 字节 → 文件大小 */
export function formatFileSize(bytes) {
  if (bytes === null || bytes === undefined || bytes === '') return '—'
  const n = Number(bytes)
  if (Number.isNaN(n)) return '—'
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
  return `${(n / 1024 / 1024).toFixed(1)} MB`
}

/** 百分比数字（0~100）→ 文本，保留两位小数 */
export function formatPercent(value) {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  return Number.isNaN(n) ? '—' : `${n.toFixed(2)}%`
}

/**
 * 安全渲染后端返回的 <em> 高亮。
 *
 * 后端 ArticleSearchService 直接把 keyword 包进 <em>，并明确要求前端入口转义。
 * 这里先整体转义，再把 <em>/</em> 还原——只允许这两个标签，避免 v-html 注入。
 */
export function safeHighlight(value) {
  if (value === null || value === undefined) return ''
  const escaped = String(value).replace(/[&<>"']/g, (ch) => {
    switch (ch) {
      case '&':
        return '&amp;'
      case '<':
        return '&lt;'
      case '>':
        return '&gt;'
      case '"':
        return '&quot;'
      default:
        return '&#39;'
    }
  })
  return escaped
    .replace(/&lt;em&gt;/g, '<em>')
    .replace(/&lt;\/em&gt;/g, '</em>')
}

/** 数字千分位 */
export function formatNumber(value) {
  if (value === null || value === undefined || value === '') return '0'
  const n = Number(value)
  return Number.isNaN(n) ? String(value) : n.toLocaleString('zh-CN')
}
