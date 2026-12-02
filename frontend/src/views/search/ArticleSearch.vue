<!--
  文章检索（成员D）
  数据源：GET /api/v1/search/article
  - 关键字 / 分类 / 标签 / 时间 / 状态 / 排序
  - 后端返回的 title/summary 含 <em> 高亮；前端用 safeHighlight 只放行 <em>，避免 v-html 注入
-->
<template>
  <div class="article-search">
    <div class="search-hero">
      <div class="search-hero__copy">
        <p class="search-hero__eyebrow">CONTENT SEARCH</p>
        <h1 class="search-hero__title">文章检索</h1>
        <p class="search-hero__desc">从检索索引中按关键字、分类、标签与时间快速定位内容。</p>
      </div>
      <div class="search-hero__box">
        <el-input
          v-model="filters.keyword"
          size="large"
          clearable
          placeholder="输入标题、摘要或关键词，例如：Spring"
          class="search-hero__input"
          @keyup.enter="onSearch"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
          <template #append>
            <el-button type="primary" :loading="loading" @click="onSearch">搜索</el-button>
          </template>
        </el-input>
        <p class="search-hero__hint">
          共 {{ total }} 条结果 · 排序：{{ filters.sort === 'heat' ? '按热度' : '按发布时间' }}
        </p>
      </div>
    </div>

    <div class="app-card filter-card">
      <div class="filter-bar">
        <el-select v-model="filters.categoryId" placeholder="分类" clearable class="filter-select">
          <el-option v-for="c in categoryOptions" :key="c.id" :label="c.label" :value="c.id" />
        </el-select>
        <el-select
          v-model="filters.tagIds"
          multiple
          collapse-tags
          collapse-tags-tooltip
          placeholder="标签（任一命中）"
          clearable
          class="filter-tag"
        >
          <el-option v-for="t in tagOptions" :key="t.id" :label="t.tagName" :value="t.id" />
        </el-select>
        <el-select v-model="filters.status" placeholder="文章状态" clearable class="filter-select">
          <el-option v-for="o in ARTICLE_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-date-picker
          v-model="dateRange"
          type="daterange"
          unlink-panels
          range-separator="至"
          start-placeholder="发布开始"
          end-placeholder="发布结束"
          value-format="YYYY-MM-DD"
          class="filter-date"
        />
        <el-select v-model="filters.sort" class="filter-select">
          <el-option label="按发布时间" value="publish_time" />
          <el-option label="按热度" value="heat" />
        </el-select>
        <div class="filter-bar__actions">
          <el-button type="primary" :loading="loading" @click="onSearch">查询</el-button>
          <el-button @click="onReset">重置</el-button>
        </div>
      </div>
    </div>

    <div v-loading="loading" class="result-area">
      <div v-if="records.length" class="result-list">
        <article v-for="row in records" :key="row.id" class="result-card">
          <div class="result-card__main">
            <h2 class="result-title">
              <a href="javascript:void(0)" @click="goDetail(row)">
                <span v-html="safeHighlight(row.title)" />
              </a>
            </h2>
            <p v-if="row.summary" class="result-summary" v-html="safeHighlight(row.summary)" />
            <div class="result-meta">
              <span class="meta-item">
                <el-icon><FolderOpened /></el-icon>
                {{ row.categoryName || '未分类' }}
              </span>
              <span class="meta-item">
                <el-icon><User /></el-icon>
                {{ row.authorName || '—' }}
              </span>
              <span class="meta-item">
                <el-icon><Clock /></el-icon>
                {{ formatDateTime(row.publishTime) }}
              </span>
              <span v-for="tag in splitTags(row.tagNames)" :key="tag" class="tag-chip">
                <el-icon><PriceTag /></el-icon>
                {{ tag }}
              </span>
            </div>
          </div>
          <div class="result-card__side">
            <div class="heat-badge" :title="`热度 ${row.heat || 0}`">
              <el-icon><TrendCharts /></el-icon>
              <span>{{ row.heat || 0 }}</span>
            </div>
            <el-button link type="primary" @click="goDetail(row)">查看详情</el-button>
          </div>
        </article>
      </div>
      <el-empty v-else-if="!loading" description="没有找到匹配的文章，换个关键字试试" :image-size="130" />
    </div>

    <div v-if="total > 0" class="pager">
      <el-pagination
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="loadResults"
        @size-change="onSizeChange"
      />
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  Clock,
  FolderOpened,
  PriceTag,
  Search,
  TrendCharts,
  User
} from '@element-plus/icons-vue'
import { getCategoryTree, listTags } from '@/api/modules/metadata'
import { searchArticles } from '@/api/modules/search'
import { ARTICLE_STATUS_OPTIONS } from '@/utils/dict'
import { formatDateTime, safeHighlight } from '@/utils/format'

defineOptions({ name: 'ArticleSearch' })

const router = useRouter()

const loading = ref(false)
const records = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const dateRange = ref([])
const categoryOptions = ref([])
const tagOptions = ref([])

const filters = reactive({
  keyword: '',
  categoryId: null,
  tagIds: [],
  status: null,
  sort: 'publish_time'
})

function flattenCategories(nodes, depth = 0, out = []) {
  ;(nodes || []).forEach((node) => {
    out.push({
      id: node.id,
      label: `${'　'.repeat(depth)}${node.categoryName || `分类 ${node.id}`}`
    })
    if (node.children?.length) flattenCategories(node.children, depth + 1, out)
  })
  return out
}

async function loadOptions() {
  try {
    const tree = await getCategoryTree()
    categoryOptions.value = flattenCategories(Array.isArray(tree) ? tree : [])
  } catch (e) {
    categoryOptions.value = []
  }
  try {
    const page = await listTags({ page: 1, size: 100, status: 1 })
    tagOptions.value = page?.records || []
  } catch (e) {
    tagOptions.value = []
  }
}

async function loadResults() {
  loading.value = true
  try {
    const params = {
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      sort: filters.sort
    }
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    if (filters.categoryId) params.categoryId = filters.categoryId
    if (filters.tagIds?.length) params.tagIds = filters.tagIds.join(',')
    if (filters.status !== null && filters.status !== '') params.status = filters.status
    if (dateRange.value?.length === 2) {
      params.beginTime = `${dateRange.value[0]} 00:00:00`
      params.endTime = `${dateRange.value[1]} 23:59:59`
    }
    const data = await searchArticles(params)
    records.value = data?.records || []
    total.value = Number(data?.total || 0)
    if (data?.current) pageNum.value = Number(data.current)
    if (data?.size) pageSize.value = Number(data.size)
  } catch (e) {
    records.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function onSearch() {
  pageNum.value = 1
  loadResults()
}

function onReset() {
  filters.keyword = ''
  filters.categoryId = null
  filters.tagIds = []
  filters.status = null
  filters.sort = 'publish_time'
  dateRange.value = []
  pageNum.value = 1
  loadResults()
}

function onSizeChange() {
  pageNum.value = 1
  loadResults()
}

function splitTags(names) {
  if (!names) return []
  return String(names)
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
    .slice(0, 4)
}

function goDetail(row) {
  if (!row?.articleId) return
  router.push(`/articles/detail/${row.articleId}`)
}

onMounted(async () => {
  await loadOptions()
  await loadResults()
})
</script>

<style scoped>
.search-hero {
  position: relative;
  padding: 28px 30px;
  margin-bottom: 16px;
  overflow: hidden;
  color: #fff;
  background: linear-gradient(120deg, #1f4fa8 0%, #2f6fed 48%, #7c5cff 100%);
  border-radius: 14px;
  box-shadow: 0 12px 30px rgba(47, 111, 237, 0.22);
}

.search-hero::before,
.search-hero::after {
  position: absolute;
  content: '';
  background: rgba(255, 255, 255, 0.08);
  border-radius: 50%;
}

.search-hero::before {
  top: -90px;
  right: 8%;
  width: 240px;
  height: 240px;
}

.search-hero::after {
  right: -40px;
  bottom: -120px;
  width: 260px;
  height: 260px;
}

.search-hero__copy,
.search-hero__box {
  position: relative;
  z-index: 1;
}

.search-hero__eyebrow {
  margin: 0 0 6px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.18em;
  opacity: 0.72;
}

.search-hero__title {
  margin: 0;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.search-hero__desc {
  margin: 6px 0 0;
  font-size: 13px;
  opacity: 0.82;
}

.search-hero__box {
  max-width: 760px;
  margin-top: 20px;
}

.search-hero__input :deep(.el-input__wrapper) {
  background: rgba(255, 255, 255, 0.96);
  box-shadow: none;
}

.search-hero__input :deep(.el-input-group__append) {
  background: #1f4fa8;
  border-color: #1f4fa8;
}

.search-hero__hint {
  margin: 8px 0 0;
  font-size: 12px;
  opacity: 0.72;
}

.filter-card {
  padding-top: 14px;
  padding-bottom: 4px;
  margin-bottom: 16px;
}

.filter-card .filter-bar {
  padding-bottom: 10px;
  margin-bottom: 0;
  border-bottom: none;
}

.filter-select {
  width: 140px;
}

.filter-tag {
  width: 220px;
}

.filter-date {
  width: 250px;
}

.result-area {
  min-height: 180px;
}

.result-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.result-card {
  display: flex;
  gap: 18px;
  align-items: flex-start;
  justify-content: space-between;
  padding: 18px 20px;
  background: var(--app-bg-card);
  border: 1px solid var(--app-border);
  border-radius: var(--app-radius);
  box-shadow: var(--app-shadow-card);
  transition: transform var(--app-transition), box-shadow var(--app-transition), border-color var(--app-transition);
}

.result-card:hover {
  border-color: rgba(47, 111, 237, 0.35);
  box-shadow: var(--app-shadow-pop);
  transform: translateY(-2px);
}

.result-card__main {
  min-width: 0;
}

.result-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
}

.result-title a {
  color: var(--app-text-1);
}

.result-title a:hover {
  color: var(--app-primary);
}

.result-title :deep(em),
.result-summary :deep(em) {
  padding: 0 2px;
  font-style: normal;
  color: #a36100;
  background: #fff1c9;
  border-radius: 3px;
}

.result-summary {
  margin: 8px 0 0;
  font-size: 13px;
  line-height: 1.75;
  color: var(--app-text-2);
  word-break: break-all;
}

.result-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 14px;
  align-items: center;
  margin-top: 10px;
  font-size: 12px;
  color: var(--app-text-3);
}

.meta-item,
.tag-chip {
  display: inline-flex;
  gap: 4px;
  align-items: center;
}

.tag-chip {
  padding: 2px 8px;
  color: #5b6b8c;
  background: #f2f5fb;
  border-radius: 10px;
}

.result-card__side {
  display: flex;
  flex-shrink: 0;
  flex-direction: column;
  gap: 10px;
  align-items: flex-end;
}

.heat-badge {
  display: inline-flex;
  gap: 5px;
  align-items: center;
  padding: 5px 10px;
  font-size: 12px;
  font-weight: 600;
  color: #b35c00;
  background: linear-gradient(135deg, #fff4e0, #ffe6bd);
  border-radius: 20px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 18px;
}

@media (max-width: 900px) {
  .search-hero {
    padding: 22px;
  }

  .filter-select,
  .filter-tag,
  .filter-date {
    width: 100%;
  }

  .result-card {
    flex-direction: column;
  }

  .result-card__side {
    flex-direction: row;
    align-items: center;
  }
}
</style>
