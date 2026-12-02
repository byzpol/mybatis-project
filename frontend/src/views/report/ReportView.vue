<!--
  数据统计（成员D）
  数据源：GET /api/v1/reports/overview + /types
  说明：后端目前只有实时概览与指标重算；/reports/export 尚未实现，
        因此“导出报表”按钮置灰并给出说明，不伪造功能。
-->
<template>
  <div class="report-view">
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">数据统计</h1>
        <p class="page-header__desc">
          文章、分类、标签与操作的运营概览；统计数据按“未逻辑删除”口径实时计算。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button :loading="loading" @click="loadAll">
          <el-icon><Refresh /></el-icon>
          <span>刷新</span>
        </el-button>
        <el-tooltip content="后端 /reports/export 尚未实现，暂不提供报表导出" placement="bottom">
          <span>
            <el-button disabled>
              <el-icon><Download /></el-icon>
              <span>导出报表</span>
            </el-button>
          </span>
        </el-tooltip>
        <el-dropdown trigger="click" @command="onRecalc">
          <el-button type="primary" :loading="recalcLoading">
            <el-icon><DataAnalysis /></el-icon>
            <span>重算指标</span>
            <el-icon class="el-icon--right"><ArrowDown /></el-icon>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="">全部维度</el-dropdown-item>
              <el-dropdown-item v-for="d in REPORT_DIM_OPTIONS" :key="d.value" :command="d.value">
                {{ d.label }}
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </div>

    <div class="stat-grid">
      <StatCard label="文章总数" :value="overview.articleTotal" hint="cms_article 未删除" tone="primary" :icon="Document" />
      <StatCard label="分类总数" :value="overview.categoryTotal" hint="cms_category 未删除" tone="violet" :icon="Files" />
      <StatCard label="标签总数" :value="overview.tagTotal" hint="cms_tag 未删除" tone="success" :icon="PriceTag" />
      <StatCard label="文章标签关联" :value="overview.articleTagTotal" hint="cms_article_tag 关联行" tone="warning" :icon="Connection" />
    </div>

    <div class="report-grid">
      <div class="app-card">
        <div class="panel-head">
          <div>
            <h2 class="panel-title">文章状态分布</h2>
            <p class="panel-desc">按当前状态统计；状态口径与文章列表一致。</p>
          </div>
          <span class="panel-meta">统计日期 {{ overview.statDate || '—' }}</span>
        </div>
        <div v-if="statusRows.length" class="status-bars">
          <div v-for="row in statusRows" :key="row.status" class="status-bar">
            <div class="status-bar__head">
              <span class="status-bar__label">
                <i class="status-dot" :style="{ backgroundColor: statusColor(row.status) }" />
                {{ row.statusDesc || statusLabel(row.status) }}
              </span>
              <span class="status-bar__value">{{ row.cnt }} 篇</span>
            </div>
            <div class="status-bar__track">
              <div
                class="status-bar__fill"
                :style="{ width: percent(row.cnt), backgroundColor: statusColor(row.status) }"
              />
            </div>
          </div>
        </div>
        <el-empty v-else description="暂无统计数据" :image-size="100" />
      </div>

      <div class="app-card">
        <div class="panel-head">
          <div>
            <h2 class="panel-title">分类内容分布</h2>
            <p class="panel-desc">按分类统计文章数量，取 Top 分类。</p>
          </div>
          <span class="panel-meta">{{ overview.statPeriod || '实时' }}</span>
        </div>
        <div v-if="categoryRows.length" class="category-list">
          <div v-for="(row, idx) in categoryRows" :key="row.label" class="category-row">
            <span class="category-rank" :class="`is-top-${idx + 1}`">{{ idx + 1 }}</span>
            <span class="category-name">{{ row.label || '未分类' }}</span>
            <div class="category-track">
              <div class="category-fill" :style="{ width: categoryPercent(row.cnt) }" />
            </div>
            <span class="category-value">{{ row.cnt }}</span>
          </div>
        </div>
        <el-empty v-else description="暂无分类统计" :image-size="100" />
      </div>
    </div>

    <div class="app-card report-types">
      <div class="panel-head">
        <div>
          <h2 class="panel-title">统计维度</h2>
          <p class="panel-desc">点击“重算指标”可按维度刷新 sys_report 中的指标值。</p>
        </div>
        <span class="panel-meta">生成于 {{ formatDateTime(overview.generatedAt) }}</span>
      </div>
      <div class="type-grid">
        <div v-for="type in reportTypes" :key="type.dim" class="type-card">
          <div class="type-card__head">
            <span class="type-card__name">{{ type.name }}</span>
            <el-tag :type="type.implemented ? 'success' : 'info'" effect="light" round size="small">
              {{ type.implemented ? '已实现' : '未实现' }}
            </el-tag>
          </div>
          <p class="type-card__desc">{{ type.description || '—' }}</p>
          <div class="type-card__metrics">
            <el-tag v-for="m in type.metricCodes || []" :key="m" effect="plain" size="small" type="info">
              {{ m }}
            </el-tag>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import {
  ArrowDown,
  Connection,
  DataAnalysis,
  Document,
  Download,
  Files,
  PriceTag,
  Refresh
} from '@element-plus/icons-vue'
import StatCard from '@/components/StatCard.vue'
import { getReportOverview, getReportTypes, recalcReport } from '@/api/modules/report'
import { ARTICLE_STATUS_OPTIONS, REPORT_DIM_OPTIONS } from '@/utils/dict'
import { formatDateTime } from '@/utils/format'

defineOptions({ name: 'ReportView' })

const loading = ref(false)
const recalcLoading = ref(false)
const reportTypes = ref([])
const overview = reactive({
  articleTotal: 0,
  categoryTotal: 0,
  tagTotal: 0,
  articleTagTotal: 0,
  articleStatusDistribution: [],
  categoryDistribution: [],
  statPeriod: '',
  statDate: '',
  generatedAt: ''
})

const statusRows = computed(() =>
  [...(overview.articleStatusDistribution || [])]
    .filter((row) => Number(row.cnt) > 0)
    .sort((a, b) => Number(b.cnt) - Number(a.cnt))
)

const categoryRows = computed(() =>
  [...(overview.categoryDistribution || [])]
    .filter((row) => Number(row.cnt) > 0)
    .sort((a, b) => Number(b.cnt) - Number(a.cnt))
    .slice(0, 8)
)

const maxStatusCnt = computed(() =>
  Math.max(1, ...statusRows.value.map((row) => Number(row.cnt) || 0))
)

const maxCategoryCnt = computed(() =>
  Math.max(1, ...categoryRows.value.map((row) => Number(row.cnt) || 0))
)

function percent(cnt) {
  return `${Math.max(4, (Number(cnt) / maxStatusCnt.value) * 100)}%`
}

function categoryPercent(cnt) {
  return `${Math.max(4, (Number(cnt) / maxCategoryCnt.value) * 100)}%`
}

function statusLabel(code) {
  return ARTICLE_STATUS_OPTIONS.find((o) => o.value === code)?.label || `状态 ${code}`
}

const STATUS_COLORS = {
  0: '#8b95a5',
  1: '#d98b16',
  2: '#d98b16',
  3: '#2e9e5b',
  4: '#d64545',
  5: '#2e9e5b',
  6: '#2f6fed',
  7: '#7a8699',
  8: '#7a8699',
  9: '#7a8699'
}

function statusColor(code) {
  return STATUS_COLORS[code] || '#8b95a5'
}

async function loadAll() {
  loading.value = true
  try {
    const [types, data] = await Promise.all([getReportTypes(), getReportOverview()])
    reportTypes.value = Array.isArray(types) ? types : []
    Object.assign(overview, data || {})
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    loading.value = false
  }
}

async function onRecalc(dim) {
  recalcLoading.value = true
  try {
    const count = await recalcReport(dim)
    ElMessage.success(`指标已重算${dim ? `（${dim}）` : '（全部维度）'}，共 ${count ?? 0} 项`)
    await loadAll()
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    recalcLoading.value = false
  }
}

onMounted(loadAll)
</script>

<style scoped>
.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.report-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 0.85fr);
  gap: 16px;
  margin-bottom: 16px;
}

.panel-head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 16px;
}

.panel-title {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--app-text-1);
}

.panel-desc {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--app-text-3);
}

.panel-meta {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--app-text-3);
}

.status-bars {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.status-bar__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
  font-size: 13px;
}

.status-bar__label {
  display: flex;
  gap: 6px;
  align-items: center;
  color: var(--app-text-2);
}

.status-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.status-bar__value {
  font-variant-numeric: tabular-nums;
  color: var(--app-text-3);
}

.status-bar__track {
  height: 9px;
  overflow: hidden;
  background: #f0f3f8;
  border-radius: 6px;
}

.status-bar__fill {
  height: 100%;
  border-radius: 6px;
  transition: width 400ms ease;
}

.category-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.category-row {
  display: grid;
  grid-template-columns: 22px 78px minmax(0, 1fr) 40px;
  gap: 8px;
  align-items: center;
  font-size: 13px;
}

.category-rank {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  font-size: 11px;
  color: var(--app-text-3);
  background: #f0f3f8;
  border-radius: 6px;
}

.category-rank.is-top-1 {
  color: #fff;
  background: #d64545;
}
.category-rank.is-top-2 {
  color: #fff;
  background: #d98b16;
}
.category-rank.is-top-3 {
  color: #fff;
  background: #2f6fed;
}

.category-name {
  overflow: hidden;
  color: var(--app-text-2);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.category-track {
  height: 8px;
  overflow: hidden;
  background: #f0f3f8;
  border-radius: 6px;
}

.category-fill {
  height: 100%;
  background: linear-gradient(90deg, var(--app-primary), #7c5cff);
  border-radius: 6px;
  transition: width 400ms ease;
}

.category-value {
  font-variant-numeric: tabular-nums;
  color: var(--app-text-3);
  text-align: right;
}

.report-types {
  margin-bottom: 8px;
}

.type-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.type-card {
  padding: 14px;
  background: #f8fafc;
  border: 1px solid var(--app-border);
  border-radius: var(--app-radius-sm);
}

.type-card__head {
  display: flex;
  gap: 8px;
  align-items: center;
  justify-content: space-between;
}

.type-card__name {
  font-size: 13px;
  font-weight: 600;
  color: var(--app-text-1);
}

.type-card__desc {
  min-height: 34px;
  margin: 8px 0 10px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--app-text-3);
}

.type-card__metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

@media (max-width: 1200px) {
  .stat-grid,
  .type-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .report-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .stat-grid,
  .type-grid {
    grid-template-columns: 1fr;
  }
}
</style>
