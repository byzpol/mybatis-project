<!--
  登录日志（成员D）
  登录成功/失败都会落库；失败记录保留输入的用户名，是排查撞库/爆破的主要依据。
  注意口径：login_status = 1 成功 / 2 失败，与操作日志的 1/0 不同。
-->
<template>
  <div class="login-log">
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">登录日志</h1>
        <p class="page-header__desc">
          记录每次登录的账号、IP、客户端与结果；失败记录可用于识别连续爆破。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button :loading="statsLoading" @click="loadStats">
          <el-icon><Refresh /></el-icon>
          <span>刷新统计</span>
        </el-button>
      </div>
    </div>

    <div class="stat-grid">
      <StatCard label="登录总数" :value="stats.loginTotal" hint="当前库内登录日志总量" tone="primary" :icon="User" />
      <StatCard label="登录成功" :value="stats.loginSuccess" hint="login_status = 1" tone="success" :icon="CircleCheck" />
      <StatCard label="登录失败" :value="stats.loginFail" hint="login_status = 2" tone="danger" :icon="CircleClose" />
      <StatCard
        label="失败率"
        :value="stats.loginFailRate == null ? '—' : stats.loginFailRate"
        suffix="%"
        hint="近 7 天统计口径"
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
          <el-input v-model="query.username" placeholder="登录账号" clearable class="filter-input" />
          <el-select v-model="query.loginStatus" placeholder="登录结果" clearable class="filter-select">
            <el-option v-for="o in LOGIN_STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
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

        <template #col-loginTime="{ row }">
          <span class="mono-text">{{ formatDateTime(row.loginTime) }}</span>
        </template>

        <template #col-loginStatus="{ row }">
          <el-tag :type="row.loginStatus === 1 ? 'success' : 'danger'" effect="light" round size="small">
            {{ row.loginStatus === 1 ? '成功' : '失败' }}
          </el-tag>
        </template>

        <template #col-userAgent="{ row }">
          <span class="agent-text" :title="row.userAgent">{{ row.userAgent || '—' }}</span>
        </template>

        <template #col-actions="{ row }">
          <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
        </template>
      </PageTable>
    </div>

    <el-drawer v-model="detailVisible" title="登录日志详情" size="480px" append-to-body>
      <template v-if="current">
        <div class="detail-head">
          <div>
            <p class="detail-title">{{ current.username }}</p>
            <p class="detail-sub">{{ formatDateTime(current.loginTime) }}</p>
          </div>
          <el-tag :type="current.loginStatus === 1 ? 'success' : 'danger'" effect="dark" round>
            {{ current.loginStatus === 1 ? '登录成功' : '登录失败' }}
          </el-tag>
        </div>
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="用户 ID">{{ current.userId ?? '—' }}</el-descriptions-item>
          <el-descriptions-item label="IP">{{ current.ip || '—' }}</el-descriptions-item>
          <el-descriptions-item label="结果说明">{{ current.message || current.loginStatusDesc || '—' }}</el-descriptions-item>
          <el-descriptions-item label="User-Agent">
            <span class="agent-detail">{{ current.userAgent || '—' }}</span>
          </el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { CircleCheck, CircleClose, Refresh, User, Warning } from '@element-plus/icons-vue'
import PageTable from '@/components/PageTable.vue'
import StatCard from '@/components/StatCard.vue'
import { getLogStats, pageLoginLogs } from '@/api/modules/log'
import { LOGIN_STATUS_OPTIONS } from '@/utils/dict'
import { formatDateTime } from '@/utils/format'

defineOptions({ name: 'LoginLog' })

const tableRef = ref(null)
const dateRange = ref([])
const detailVisible = ref(false)
const current = ref(null)

const query = reactive({
  username: '',
  loginStatus: null
})

const columns = [
  { prop: 'loginTime', label: '登录时间', width: 168 },
  { prop: 'username', label: '账号', width: 130 },
  { prop: 'ip', label: 'IP', width: 140 },
  { prop: 'loginStatus', label: '结果', width: 86, align: 'center' },
  { prop: 'message', label: '说明', minWidth: 160 },
  { prop: 'userAgent', label: '客户端', minWidth: 220 },
  { prop: 'actions', label: '操作', width: 76, align: 'center', fixed: 'right', overflowTip: false }
]

function request(params) {
  const p = { ...params }
  if (dateRange.value?.length === 2) {
    p.beginTime = `${dateRange.value[0]} 00:00:00`
    p.endTime = `${dateRange.value[1]} 23:59:59`
  }
  return pageLoginLogs(p)
}

function onReset() {
  dateRange.value = []
}

const stats = reactive({
  loginTotal: 0,
  loginSuccess: 0,
  loginFail: 0,
  loginFailRate: null
})
const statsLoading = ref(false)

async function loadStats() {
  statsLoading.value = true
  try {
    const data = await getLogStats(7)
    stats.loginTotal = data?.loginTotal ?? 0
    stats.loginSuccess = data?.loginSuccess ?? 0
    stats.loginFail = data?.loginFail ?? 0
    stats.loginFailRate = data?.loginFailRate ?? null
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    statsLoading.value = false
  }
}

function openDetail(row) {
  current.value = row
  detailVisible.value = true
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

.agent-text {
  display: inline-block;
  max-width: 100%;
  overflow: hidden;
  color: var(--app-text-3);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.detail-head {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  justify-content: space-between;
  padding: 14px 16px;
  margin-bottom: 14px;
  background: linear-gradient(135deg, rgba(47, 111, 237, 0.08), rgba(46, 158, 91, 0.06));
  border: 1px solid var(--app-border);
  border-radius: var(--app-radius);
}

.detail-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--app-text-1);
}

.detail-sub {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--app-text-3);
}

.agent-detail {
  font-size: 12px;
  line-height: 1.7;
  color: var(--app-text-3);
  word-break: break-all;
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
