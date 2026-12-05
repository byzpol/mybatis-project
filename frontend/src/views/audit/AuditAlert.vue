<!--
  审计告警（成员D）
  数据来源：GET /api/v1/audit/alert?state=2&limit=200
  状态机：2 已告警 → 3 审计中（认领）→ 4 已闭环（出具结论）
  说明：接口返回 List 而非 PageResult，本页在前端做等级/状态筛选与分页。
-->
<template>
  <div class="audit-alert">
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">审计告警</h1>
        <p class="page-header__desc">
          规则引擎按高频操作、越权尝试、异常时段等规则匹配日志；认领后进入审计，结论闭环留痕。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button :loading="loading" @click="loadAlerts">
          <el-icon><Refresh /></el-icon>
          <span>刷新</span>
        </el-button>
        <el-button type="primary" :loading="scanning" @click="onScan">
          <el-icon><Aim /></el-icon>
          <span>立即扫描</span>
        </el-button>
      </div>
    </div>

    <div class="stat-grid">
      <StatCard label="待认领" :value="countByState(2)" hint="已告警，等待审计员认领" tone="danger" :icon="Warning" />
      <StatCard label="审计中" :value="countByState(3)" hint="已认领，正在核实" tone="warning" :icon="Clock" />
      <StatCard label="已闭环" :value="countByState(4)" hint="已出具审计结论" tone="success" :icon="CircleCheck" />
      <StatCard label="高危告警" :value="highLevelCount" hint="alert_level = 3" tone="violet" :icon="Bell" />
    </div>

    <div class="app-card">
      <div class="filter-bar">
        <el-select v-model="filterState" placeholder="审计状态" clearable class="filter-select">
          <el-option label="待认领" :value="2" />
          <el-option label="审计中" :value="3" />
          <el-option label="已闭环" :value="4" />
        </el-select>
        <el-select v-model="filterLevel" placeholder="最低告警等级" clearable class="filter-select">
          <el-option label="低" :value="1" />
          <el-option label="中" :value="2" />
          <el-option label="高" :value="3" />
        </el-select>
        <el-input v-model="keyword" placeholder="模块 / 操作人 / 规则码" clearable class="filter-input">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <div class="filter-bar__actions">
          <el-button @click="resetFilter">重置</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="pagedAlerts" border stripe>
        <el-table-column type="index" label="序号" width="56" align="center" :index="indexMethod" />
        <el-table-column label="告警时间" width="150">
          <template #default="{ row }">
            <span class="mono-text">{{ formatDateTime(row.operTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="module" label="模块" width="100" show-overflow-tooltip />
        <el-table-column prop="operDesc" label="操作" min-width="160" show-overflow-tooltip />
        <el-table-column prop="operName" label="操作人" width="100" show-overflow-tooltip />

        <el-table-column prop="ruleCode" label="命中规则" width="100" show-overflow-tooltip />
        <el-table-column label="等级" width="70" align="center">
          <template #default="{ row }">
            <el-tag :type="levelMeta(row.alertLevel).type" effect="light" round size="small">
              {{ levelMeta(row.alertLevel).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="stateMeta(row.logState).type" effect="light" round size="small">
              {{ row.logStateDesc || stateMeta(row.logState).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" align="center" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <el-button link type="primary" size="small" @click="openDetail(row)">详情</el-button>
              <el-button
                v-if="row.logState === 2"
                link
                type="warning"
                size="small"
                @click="onClaim(row)"
              >
                认领
              </el-button>
              <el-button
                v-else-if="row.logState === 3"
                link
                type="success"
                size="small"
                @click="openClose(row)"
              >
                闭环
              </el-button>
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无告警，系统运行平稳" :image-size="110" />
        </template>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="pageSize"
          :total="filteredAlerts.length"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
        />
      </div>
    </div>

    <!-- 详情 -->
    <el-drawer v-model="detailVisible" title="告警详情" size="560px" append-to-body>
      <template v-if="current">
        <div class="detail-head">
          <div>
            <p class="detail-title">{{ current.operDesc || current.module }}</p>
            <p class="detail-sub">{{ formatDateTime(current.operTime) }} · {{ current.operName || '未知用户' }}</p>
          </div>
          <div class="detail-tags">
            <el-tag :type="levelMeta(current.alertLevel).type" effect="dark" round>
              {{ levelMeta(current.alertLevel).label }}危
            </el-tag>
            <el-tag :type="stateMeta(current.logState).type" effect="light" round>
              {{ current.logStateDesc || stateMeta(current.logState).label }}
            </el-tag>
          </div>
        </div>

        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="规则码">{{ current.ruleCode || '—' }}</el-descriptions-item>
          <el-descriptions-item label="告警等级">{{ levelMeta(current.alertLevel).label }}</el-descriptions-item>
          <el-descriptions-item label="模块">{{ current.module || '—' }}</el-descriptions-item>
          <el-descriptions-item label="操作类型">{{ current.operTypeDesc || current.operType || '—' }}</el-descriptions-item>
          <el-descriptions-item label="操作人">{{ current.operName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="IP">{{ current.operIp || '—' }}</el-descriptions-item>
          <el-descriptions-item label="请求地址" :span="2">
            <span class="mono-text">{{ current.requestUrl || '—' }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="traceId" :span="2">
            <span class="mono-text">{{ current.traceId || '—' }}</span>
          </el-descriptions-item>
          <el-descriptions-item v-if="current.auditResult" label="审计结论" :span="2">
            {{ current.auditResult }}
          </el-descriptions-item>
          <el-descriptions-item label="闭环时间" :span="2">{{ formatDateTime(current.closeTime) }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-block">
          <p class="detail-block__title">请求参数（后端已脱敏/截断）</p>
          <pre class="detail-pre">{{ prettyJson(current.requestParam) }}</pre>
        </div>
      </template>
    </el-drawer>

    <!-- 闭环 -->
    <el-dialog v-model="closeVisible" title="闭环审计告警" width="520px" :close-on-click-modal="false">
      <p class="close-tip">
        告警 #{{ closeRow?.id }} · {{ closeRow?.module }} / {{ closeRow?.operDesc }}
      </p>
      <el-input
        v-model="auditResult"
        type="textarea"
        :rows="5"
        maxlength="500"
        show-word-limit
        placeholder="请填写审计结论与整改措施（必填，会写入告警记录）"
      />
      <p class="close-hint">闭环后状态变为“已闭环”，该记录才允许被归档。</p>
      <template #footer>
        <el-button @click="closeVisible = false">取消</el-button>
        <el-button type="primary" :loading="closing" :disabled="!auditResult.trim()" @click="onClose">
          确认闭环
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import { Aim, Bell, CircleCheck, Clock, Refresh, Search, Warning } from '@element-plus/icons-vue'
import StatCard from '@/components/StatCard.vue'
import { claimAlert, closeAlert, listAlerts, scanAlerts } from '@/api/modules/audit'
import { ALERT_LEVEL_MAP, LOG_STATE_MAP, metaOf } from '@/utils/dict'
import { formatDateTime } from '@/utils/format'

defineOptions({ name: 'AuditAlert' })

const allAlerts = ref([])
const loading = ref(false)
const scanning = ref(false)
const filterState = ref(null)
const filterLevel = ref(null)
const keyword = ref('')
const page = ref(1)
const pageSize = ref(10)

const detailVisible = ref(false)
const current = ref(null)

const closeVisible = ref(false)
const closeRow = ref(null)
const auditResult = ref('')
const closing = ref(false)

async function loadAlerts() {
  loading.value = true
  try {
    const list = await listAlerts({ state: 2, limit: 200 })
    allAlerts.value = Array.isArray(list) ? list : []
  } catch (e) {
    allAlerts.value = []
  } finally {
    loading.value = false
  }
}

const filteredAlerts = computed(() => {
  const text = keyword.value.trim().toLowerCase()
  return allAlerts.value.filter((row) => {
    if (filterState.value && row.logState !== filterState.value) return false
    if (filterLevel.value && (row.alertLevel || 0) < filterLevel.value) return false
    if (!text) return true
    return [row.module, row.operName, row.ruleCode, row.operDesc]
      .filter(Boolean)
      .some((v) => String(v).toLowerCase().includes(text))
  })
})

const pagedAlerts = computed(() => {
  const start = (page.value - 1) * pageSize.value
  return filteredAlerts.value.slice(start, start + pageSize.value)
})

watch([filterState, filterLevel, keyword], () => {
  page.value = 1
})

function indexMethod(index) {
  return (page.value - 1) * pageSize.value + index + 1
}

function countByState(state) {
  return allAlerts.value.filter((row) => row.logState === state).length
}

const highLevelCount = computed(() => allAlerts.value.filter((row) => row.alertLevel === 3).length)

function stateMeta(code) {
  return metaOf(LOG_STATE_MAP, code)
}

function levelMeta(code) {
  return metaOf(ALERT_LEVEL_MAP, code)
}

async function onScan() {
  scanning.value = true
  try {
    const count = await scanAlerts()
    ElMessage.success(`扫描完成，本次处理 ${count ?? 0} 条日志`)
    await loadAlerts()
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    scanning.value = false
  }
}

async function onClaim(row) {
  try {
    await claimAlert(row.id)
    ElMessage.success('已认领，状态更新为“审计中”')
    await loadAlerts()
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  }
}

function openClose(row) {
  closeRow.value = row
  auditResult.value = ''
  closeVisible.value = true
}

async function onClose() {
  if (!closeRow.value || !auditResult.value.trim()) return
  closing.value = true
  try {
    await closeAlert(closeRow.value.id, auditResult.value.trim())
    ElMessage.success('已闭环')
    closeVisible.value = false
    await loadAlerts()
  } catch (e) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    closing.value = false
  }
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

function resetFilter() {
  filterState.value = null
  filterLevel.value = null
  keyword.value = ''
}

onMounted(loadAlerts)
</script>

<style scoped>
.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.filter-input {
  width: 220px;
}

.filter-select {
  width: 150px;
}

.row-actions {
  display: flex;
  gap: 4px;
  justify-content: center;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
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
  background: linear-gradient(135deg, rgba(214, 69, 69, 0.08), rgba(217, 139, 22, 0.08));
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

.detail-tags {
  display: flex;
  gap: 6px;
  flex-shrink: 0;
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
  max-height: 260px;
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

.close-tip {
  margin: 0 0 10px;
  font-size: 13px;
  color: var(--app-text-2);
}

.close-hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--app-text-3);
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
  .filter-select {
    width: 100%;
  }
}
</style>
