<!--
  操作日志（成员D）
  - 统计卡片：操作总量 / 成功 / 失败 / 登录失败率
  - 查询：模块、操作人、操作类型、结果、时间区间
  - 表格：PageTable 统一分页
  - 详情：抽屉展示请求参数 / 响应 / 异常 / traceId
  - 归档：仅 log:archive 可见，结果在弹窗内展示
-->
<template>
  <div class="oper-log">
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">操作日志</h1>
        <p class="page-header__desc">
          全系统写操作由 @OperLog 切面自动采集；支持按模块、操作人、结果与时间追溯。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button :loading="statsLoading" @click="loadStats">
          <el-icon><Refresh /></el-icon>
          <span>刷新统计</span>
        </el-button>
        <el-button v-if="canArchive" type="primary" plain @click="archiveVisible = true">
          <el-icon><Delete /></el-icon>
          <span>日志归档</span>
        </el-button>
      </div>
    </div>

    <div class="stat-grid">
      <StatCard label="操作总量" :value="stats.operTotal" hint="当前库内操作日志总量" tone="primary" :icon="Tickets" />
      <StatCard label="操作成功" :value="stats.operSuccess" hint="result_status = 1" tone="success" :icon="CircleCheck" />
      <StatCard label="操作失败" :value="stats.operFail" hint="result_status = 0" tone="danger" :icon="CircleClose" />
      <StatCard
        label="登录失败率"
        :value="stats.loginFailRate == null ? '—' : stats.loginFailRate"
        suffix="%"
        hint="近 7 天登录日志口径"
        tone="warning"
        :icon="Warning"
      />
    </div>

    <div class="app-card">
      <PageTable
        ref="tableRef"
        :columns="columns"
        :request="request"
        :query-model="query"
        show-index
        @reset="onReset"
      >
        <template #filter>
          <el-input v-model="query.module" placeholder="模块，如 文章管理" clearable class="filter-input" />
          <el-input v-model="query.operName" placeholder="操作人账号" clearable class="filter-input" />
          <el-select v-model="query.operType" placeholder="操作类型" clearable class="filter-select">
            <el-option v-for="o in OPER_TYPE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
          <el-select v-model="query.status" placeholder="执行结果" clearable class="filter-select">
            <el-option v-for="o in OPER_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            unlink-panels
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
            class="filter-date"
          />
        </template>

        <template #col-operTime="{ row }">
          <span class="mono-text">{{ formatDateTime(row.operTime) }}</span>
        </template>

        <template #col-status="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'" effect="light" round size="small">
            {{ row.status === 1 ? '成功' : '失败' }}
          </el-tag>
        </template>

        <template #col-logState="{ row }">
          <el-tag :type="logStateMeta(row.logState).type" effect="light" round size="small">
            {{ logStateMeta(row.logState).label }}
          </el-tag>
        </template>

        <template #col-costTime="{ row }">
          <span class="mono-text">{{ formatDuration(row.costTime) }}</span>
        </template>

        <template #col-actions="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
        </template>
      </PageTable>
    </div>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="操作日志详情" size="560px" append-to-body>
      <template v-if="current">
        <div class="detail-head">
          <div>
            <p class="detail-title">{{ current.operDesc || current.module }}</p>
            <p class="detail-sub">
              {{ current.module }} · {{ current.operTypeDesc || current.operType }} ·
              {{ formatDateTime(current.operTime) }}
            </p>
          </div>
          <el-tag :type="current.status === 1 ? 'success' : 'danger'" effect="dark" round>
            {{ current.status === 1 ? '成功' : '失败' }}
          </el-tag>
        </div>

        <el-descriptions :column="2" border size="small" class="detail-desc">
          <el-descriptions-item label="操作人">{{ current.operName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="用户 ID">{{ current.operId ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="请求方法">{{ current.requestMethod || '—' }}</el-descriptions-item>
          <el-descriptions-item label="耗时">{{ formatDuration(current.costTime) }}</el-descriptions-item>
          <el-descriptions-item label="客户端 IP">{{ current.operIp || '—' }}</el-descriptions-item>
          <el-descriptions-item label="审计状态">
            <el-tag :type="logStateMeta(current.logState).type" effect="light" round size="small">
              {{ current.logStateDesc || logStateMeta(current.logState).label }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="命中规则">{{ current.ruleCode || '—' }}</el-descriptions-item>
          <el-descriptions-item label="闭环时间">{{ formatDateTime(current.closeTime) }}</el-descriptions-item>
          <el-descriptions-item label="请求地址" :span="2">
            <span class="mono-text">{{ current.requestUrl || '—' }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="traceId" :span="2">
            <span class="mono-text">{{ current.traceId || '—' }}</span>
          </el-descriptions-item>
          <el-descriptions-item v-if="current.errorMsg" label="失败原因" :span="2">
            <span class="danger-text">{{ current.errorMsg }}</span>
          </el-descriptions-item>
          <el-descriptions-item v-if="current.auditResult" label="审计结论" :span="2">
            {{ current.auditResult }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="detail-block">
          <p class="detail-block__title">请求参数</p>
          <pre class="detail-pre">{{ prettyJson(current.requestParam) }}</pre>
        </div>
        <div v-if="current.responseResult" class="detail-block">
          <p class="detail-block__title">响应结果</p>
          <pre class="detail-pre">{{ prettyJson(current.responseResult) }}</pre>
        </div>
      </template>
    </el-drawer>

    <!-- 归档 -->
    <el-dialog v-model="archiveVisible" title="操作日志归档" width="520px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="归档会把过期日志搬到 sys_oper_log_history，再从主表删除。"
        description="只处理已采集 / 已匹配 / 已闭环的记录；未闭环告警不会被搬走。"
      />
      <el-form label-position="top" class="archive-form">
        <el-form-item label="保留最近几个月">
          <el-input-number v-model="archiveForm.keepMonths" :min="1" :max="120" controls-position="right" />
        </el-form-item>
        <el-form-item label="单次最多处理行数">
          <el-input-number v-model="archiveForm.maxRows" :min="100" :max="500000" :step="1000" controls-position="right" />
        </el-form-item>
      </el-form>
      <el-alert
        v-if="archiveResult"
        type="success"
        :closable="false"
        show-icon
        :title="`已归档 ${archiveResult.moved} 条，删除 ${archiveResult.deleted} 条，剩余 ${archiveResult.remainTotal} 条`"
        :description="`保留 ${archiveResult.keepMonths} 个月，未闭环告警 ${archiveResult.unclosedAlerts} 条，耗时 ${formatDuration(archiveResult.costMs)}`"
      />
      <template #footer>
        <el-button @click="archiveVisible = false">取消</el-button>
        <el-button type="primary" :loading="archiving" @click="onArchive">开始归档</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import {
  CircleCheck,
  CircleClose,
  Delete,
  Refresh,
  Tickets,
  Warning
} from '@element-plus/icons-vue'
import PageTable from '@/components/PageTable.vue'
import StatCard from '@/components/StatCard.vue'
import { useUserStore } from '@/store/user'
import { archiveLogs, getLogStats, pageOperLogs } from '@/api/modules/log'
import { LOG_STATE_MAP, OPER_STATUS_OPTIONS, OPER_TYPE_OPTIONS, metaOf } from '@/utils/dict'
import { formatDateTime, formatDuration } from '@/utils/format'

defineOptions({ name: 'OperLog' })

const userStore = useUserStore()
const canArchive = userStore.hasPermission('log:archive')

const tableRef = ref(null)
const dateRange = ref([])
const detailVisible = ref(false)
const current = ref(null)

const query = reactive({
  module: '',
  operName: '',
  operType: '',
  status: null
})

const columns = [
  { prop: 'operTime', label: '操作时间', width: 160 },
  { prop: 'module', label: '模块', width: 96 },
  { prop: 'operTypeDesc', label: '类型', width: 72 },
  { prop: 'operDesc', label: '操作描述', minWidth: 150 },
  { prop: 'operName', label: '操作人', width: 96 },
  { prop: 'operIp', label: 'IP', width: 96 },
  { prop: 'costTime', label: '耗时', width: 76, align: 'right' },
  { prop: 'status', label: '结果', width: 68, align: 'center' },
  { prop: 'logState', label: '审计状态', width: 88, align: 'center' },
  { prop: 'actions', label: '操作', width: 64, align: 'center', fixed: 'right', overflowTip: false }
]

function request(params) {
  const p = { ...params }
  if (dateRange.value?.length === 2) {
    p.beginTime = `${dateRange.value[0]} 00:00:00`
    p.endTime = `${dateRange.value[1]} 23:59:59`
  }
  return pageOperLogs(p)
}

function onReset() {
  dateRange.value = []
}

const stats = reactive({
  operTotal: 0,
  operSuccess: 0,
  operFail: 0,
  loginFailRate: null
})
const statsLoading = ref(false)

async function loadStats() {
  statsLoading.value = true
  try {
    const data = await getLogStats(7)
    stats.operTotal = data?.operTotal ?? 0
    stats.operSuccess = data?.operSuccess ?? 0
    stats.operFail = data?.operFail ?? 0
    stats.loginFailRate = data?.loginFailRate ?? null
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    statsLoading.value = false
  }
}

function logStateMeta(code) {
  return metaOf(LOG_STATE_MAP, code)
}

function openDetail(row) {
  current.value = row
  detailVisible.value = true
}

function prettyJson(text) {
  if (!text) return '—'
  try {
    return JSON.stringify(JSON.parse(text), null, 2)
  } catch (e) {
    return text
  }
}

const archiveVisible = ref(false)
const archiving = ref(false)
const archiveResult = ref(null)
const archiveForm = reactive({ keepMonths: 6, maxRows: 10000 })

async function onArchive() {
  archiving.value = true
  archiveResult.value = null
  try {
    const result = await archiveLogs({ ...archiveForm })
    archiveResult.value = result
    ElMessage.success('归档完成')
    tableRef.value?.reload()
    loadStats()
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    archiving.value = false
  }
}

onMounted(loadStats)
</script>

<style scoped>
.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.filter-input {
  width: 190px;
}

.filter-select {
  width: 140px;
}

.filter-date {
  width: 260px;
}

.mono-text {
  font-family: 'JetBrains Mono', Consolas, 'Courier New', monospace;
  font-size: 12.5px;
}

.detail-head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  padding: 14px 16px;
  margin-bottom: 14px;
  background: linear-gradient(135deg, rgba(47, 111, 237, 0.08), rgba(124, 92, 255, 0.06));
  border: 1px solid var(--app-border);
  border-radius: var(--app-radius);
}

.detail-title {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--app-text-1);
}

.detail-sub {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--app-text-3);
}

.detail-desc {
  margin-bottom: 16px;
}

.detail-block {
  margin-top: 14px;
}

.detail-block__title {
  margin: 0 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--app-text-2);
}

.detail-pre {
  max-height: 240px;
  padding: 12px;
  margin: 0;
  overflow: auto;
  font-family: 'JetBrains Mono', Consolas, 'Courier New', monospace;
  font-size: 12px;
  line-height: 1.65;
  color: #4b5563;
  white-space: pre-wrap;
  word-break: break-all;
  background: #f8fafc;
  border: 1px solid var(--app-border);
  border-radius: var(--app-radius-sm);
}

.danger-text {
  color: var(--app-danger);
  word-break: break-all;
}

.archive-form {
  margin: 18px 0 8px;
}

@media (max-width: 1200px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 720px) {
  .stat-grid {
    grid-template-columns: 1fr;
  }

  .filter-input,
  .filter-select,
  .filter-date {
    width: 100%;
  }
}
</style>
