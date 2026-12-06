<!--
  审批中心（成员C · 业务域三）
  ===========================================================================
  四个 tab：我的申请 / 待我审批 / 全部工单 / 统计看板（统计在顶部卡片里常驻）。
  「待我审批」只对持有 system:apply:audit 的人显示 —— 不是把它藏起来算安全，
  真正的拦截在后端切面；这里只是不给没权限的人点出 403。

  状态机（后端 ApplyStatus）：
    0 已申请 → 1 审批中 → 2 已通过
              ↘ 3 已驳回
    0/1 → 4 已撤销（申请人自己撤）

  ⚠️ 两个必须记住的点：
    1) 提交接口返回的是**工单号**（AP2026...），不是数字 id。详情/审批/撤销吃的是数字 id，
       所以提交后要再查一次"我的申请"把 id 找出来；
    2) 同一类型同时只能有一条待处理工单（再提交 13014），要么等审批、要么先撤销。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">审批中心</h1>
        <p class="page-header__desc">
          角色申请、临时授权、权限变更与回收都走工单。通过后授权立即生效，不用重新登录。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button v-if="canStats" @click="loadStats">刷新统计</el-button>
        <el-button type="primary" @click="openSubmit">发起申请</el-button>
      </div>
    </div>

    <!-- 统计看板 -->
    <div v-if="canStats" class="stat-row">
      <div v-for="s in statCards" :key="s.key" class="stat-card">
        <div class="stat-card__label">{{ s.label }}</div>
        <div class="stat-card__value">{{ s.value }}</div>
      </div>
    </div>

    <el-card shadow="never" class="apply-card">
      <el-tabs v-model="activeTab" @tab-change="onTabChange">
        <el-tab-pane label="我的申请" name="mine" />
        <el-tab-pane v-if="canAudit" label="待我审批" name="todo" />
        <el-tab-pane v-if="isAdmin" label="全部工单" name="all" />
      </el-tabs>

      <div class="apply-toolbar">
        <el-input v-model="query.applyNo" placeholder="工单号" clearable style="width: 200px" @keyup.enter="reload" @clear="reload" />
        <el-select v-model="query.applyType" placeholder="类型" clearable style="width: 140px" @change="reload">
          <el-option v-for="o in applyTypes" :key="o.code" :label="o.label" :value="o.code" />
        </el-select>
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 140px" @change="reload">
          <el-option v-for="o in applyStatuses" :key="o.code" :label="o.label" :value="o.code" />
        </el-select>
        <el-button @click="reload">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" border>
        <el-table-column prop="applyNo" label="工单号" width="180">
          <template #default="{ row }">
            <code class="code">{{ row.applyNo || '-' }}</code>
          </template>
        </el-table-column>
        <el-table-column prop="applyTypeDesc" label="类型" width="110" />
        <el-table-column prop="contentDesc" label="申请内容" min-width="220" show-overflow-tooltip />
        <el-table-column prop="applicantName" label="申请人" width="110" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">{{ row.statusDesc }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="approverName" label="审批人" width="110" />
        <el-table-column prop="createTime" label="提交时间" width="170" />
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button
              v-if="canAudit && (row.status === 0 || row.status === 1)"
              link
              type="success"
              @click="openAudit(row)"
            >
              审批
            </el-button>
            <el-button
              v-if="isMine(row) && (row.status === 0 || row.status === 1)"
              link
              type="warning"
              @click="onCancel(row)"
            >
              撤销
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          @current-change="load"
          @size-change="reload"
        />
      </div>
    </el-card>

    <!-- 发起申请 -->
    <el-dialog v-model="submitVisible" title="发起申请" width="600px" destroy-on-close>
      <el-form ref="submitRef" :model="applyForm" :rules="applyRules" label-width="96px">
        <el-form-item label="申请类型" prop="applyType">
          <el-radio-group v-model="applyForm.applyType">
            <el-radio :value="1">角色申请</el-radio>
            <el-radio :value="4">临时授权</el-radio>
            <el-radio :value="2">权限变更</el-radio>
            <el-radio :value="3">权限回收</el-radio>
          </el-radio-group>
        </el-form-item>

        <!-- 角色申请 / 临时授权：选目标角色 -->
        <el-form-item v-if="applyForm.applyType === 1 || applyForm.applyType === 4" label="目标角色" prop="targetRoleId">
          <el-select v-model="applyForm.targetRoleId" placeholder="选择要申请的角色" style="width: 100%">
            <el-option v-for="r in roleOptions" :key="r.id" :label="`${r.roleName}（${r.roleCode}）`" :value="r.id" />
          </el-select>
        </el-form-item>

        <!-- 临时授权：生效区间 -->
        <template v-if="applyForm.applyType === 4">
          <el-form-item label="生效时间" prop="startTime">
            <el-date-picker
              v-model="applyForm.startTime"
              type="datetime"
              value-format="YYYY-MM-DD HH:mm:ss"
              placeholder="开始时间"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="到期时间" prop="endTime">
            <el-date-picker
              v-model="applyForm.endTime"
              type="datetime"
              value-format="YYYY-MM-DD HH:mm:ss"
              placeholder="结束时间（10 秒 ~ 90 天）"
              style="width: 100%"
            />
          </el-form-item>
        </template>

        <!-- 权限变更：目标角色 + 最终权限清单 -->
        <template v-if="applyForm.applyType === 2">
          <el-form-item label="目标角色" prop="targetRoleId">
            <el-select v-model="applyForm.targetRoleId" placeholder="给哪个角色改权限" style="width: 100%">
              <el-option v-for="r in roleOptions" :key="r.id" :label="`${r.roleName}（${r.roleCode}）`" :value="r.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="最终权限" prop="permissionIds">
            <el-select v-model="applyForm.permissionIds" multiple filterable placeholder="选择变更后的权限清单" style="width: 100%">
              <el-option v-for="p in permOptions" :key="p.id" :label="`${p.permissionName}（${p.permissionCode}）`" :value="p.id" />
            </el-select>
          </el-form-item>
        </template>

        <!-- 权限回收：目标用户 + 角色 -->
        <template v-if="applyForm.applyType === 3">
          <el-form-item label="目标用户" prop="targetUserId">
            <el-select v-model="applyForm.targetUserId" filterable placeholder="回收谁的授权" style="width: 100%">
              <el-option v-for="u in userOptions" :key="u.id" :label="`${u.nickname || u.username}（${u.username}）`" :value="u.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="回收角色" prop="targetRoleId">
            <el-select v-model="applyForm.targetRoleId" placeholder="回收哪个角色" style="width: 100%">
              <el-option v-for="r in roleOptions" :key="r.id" :label="r.roleName" :value="r.id" />
            </el-select>
          </el-form-item>
        </template>

        <el-form-item label="申请理由" prop="reason">
          <el-input v-model="applyForm.reason" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="写清楚为什么需要，审批人靠这句话判断" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="submitVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSubmit">提交</el-button>
      </template>
    </el-dialog>

    <!-- 审批 -->
    <el-dialog v-model="auditVisible" title="审批工单" width="520px" destroy-on-close>
      <div class="audit-meta">
        <div><span class="label">工单号：</span><code class="code">{{ auditRow?.applyNo }}</code></div>
        <div><span class="label">类型：</span>{{ auditRow?.applyTypeDesc }}</div>
        <div><span class="label">内容：</span>{{ auditRow?.contentDesc }}</div>
        <div><span class="label">理由：</span>{{ auditRow?.applyReason }}</div>
      </div>
      <el-form ref="auditRef" :model="auditForm" :rules="auditRules" label-width="80px">
        <el-form-item label="结论" prop="pass">
          <el-radio-group v-model="auditForm.pass">
            <el-radio :value="true">通过</el-radio>
            <el-radio :value="false">驳回</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="意见" prop="opinion">
          <el-input v-model="auditForm.opinion" type="textarea" :rows="3" :placeholder="auditForm.pass ? '可选' : '驳回必须填写理由（13013）'" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="auditVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onAudit">提交审批</el-button>
      </template>
    </el-dialog>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="工单详情" size="520px">
      <template v-if="detail">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="工单号">{{ detail.apply?.applyNo || '-' }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ detail.apply?.applyTypeDesc }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag size="small" :type="statusTagType(detail.apply?.status)">{{ detail.apply?.statusDesc }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="申请人">{{ detail.apply?.applicantName }}</el-descriptions-item>
          <el-descriptions-item label="申请内容">{{ detail.apply?.contentDesc }}</el-descriptions-item>
          <el-descriptions-item label="申请理由">{{ detail.apply?.applyReason }}</el-descriptions-item>
          <el-descriptions-item label="审批人">{{ detail.apply?.approverName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="审批意见">{{ detail.apply?.approveOpinion || '-' }}</el-descriptions-item>
          <el-descriptions-item label="提交时间">{{ detail.apply?.createTime }}</el-descriptions-item>
        </el-descriptions>

        <h4 class="timeline-title">流转时间线</h4>
        <el-timeline>
          <el-timeline-item
            v-for="log in detail.timeline || []"
            :key="log.id"
            :timestamp="log.createTime"
            placement="top"
          >
            <div class="timeline-item">
              <strong>{{ log.actionDesc }}</strong>
              <span v-if="log.operatorName" class="timeline-op">by {{ log.operatorName }}</span>
              <p v-if="log.opinion" class="timeline-opinion">{{ log.opinion }}</p>
            </div>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-if="!(detail.timeline || []).length" description="暂无流转记录" />
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

import { useUserStore } from '@/store/user'
import { allRoles, listPermissions, userOptions as apiUserOptions, getDicts } from '@/api/modules/system'
import {
  myApplies,
  todoApplies,
  pageApplies,
  submitRoleApply,
  submitTemporaryApply,
  submitPermissionApply,
  submitRecoverApply,
  getApply,
  getApplyTimeline,
  auditApply,
  cancelApply,
  applyStats
} from '@/api/modules/approval'

defineOptions({ name: 'ApplyCenter' })

const userStore = useUserStore()
const canAudit = computed(() => userStore.hasPermission('system:apply:audit'))
const canStats = computed(() => userStore.hasPermission('system:apply:stats'))
const isAdmin = computed(() => userStore.isSuperAdmin)

const activeTab = ref('mine')
const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const loading = ref(false)
const submitting = ref(false)

const query = reactive({ applyNo: '', applyType: null, status: null })

const applyTypes = ref([
  { code: 1, label: '角色申请' },
  { code: 2, label: '权限变更' },
  { code: 3, label: '权限回收' },
  { code: 4, label: '临时授权' }
])
const applyStatuses = ref([
  { code: 0, label: '已申请' },
  { code: 1, label: '审批中' },
  { code: 2, label: '已通过' },
  { code: 3, label: '已驳回' },
  { code: 4, label: '已撤销' }
])

function statusTagType(status) {
  switch (status) {
    case 0: return 'info'
    case 1: return 'warning'
    case 2: return 'success'
    case 3: return 'danger'
    case 4: return 'info'
    default: return 'info'
  }
}

/** 这条工单是不是我自己提的（决定显不显示"撤销"） */
function isMine(row) {
  return row.applicantId === userStore.userId
}

// ---------------- 列表 ----------------
function buildParams() {
  return {
    page: page.value,
    size: size.value,
    applyNo: query.applyNo || undefined,
    applyType: query.applyType ?? undefined,
    status: query.status ?? undefined
  }
}

async function load() {
  loading.value = true
  try {
    // 三个 tab 走三个不同端点：/applies/my（只能看自己）、/applies/todo（待办）、/applies（全部）
    let res
    if (activeTab.value === 'mine') res = await myApplies(buildParams())
    else if (activeTab.value === 'todo') res = await todoApplies(buildParams())
    else res = await pageApplies(buildParams())
    rows.value = res?.records || []
    total.value = res?.total || 0
  } finally {
    loading.value = false
  }
}

function reload() {
  page.value = 1
  load()
}

function onTabChange() {
  reload()
}

// ---------------- 统计 ----------------
const stats = ref(null)
const statCards = computed(() => [
  { key: 'total', label: '工单总数', value: stats.value?.total ?? 0 },
  { key: 'processing', label: '审批中', value: stats.value?.processing ?? 0 },
  { key: 'approved', label: '已通过', value: stats.value?.approved ?? 0 },
  { key: 'rejected', label: '已驳回', value: stats.value?.rejected ?? 0 },
  { key: 'rate', label: '通过率', value: stats.value ? `${Math.round((stats.value.approveRate ?? 0) * 100)}%` : '-' }
])

async function loadStats() {
  // 统计接口有独立的 system:apply:stats 权限；作者/编辑也能发起/撤销申请，
  // 但不能因为刷新统计被 403 打断主流程，所以无权限时直接不请求。
  if (!canStats.value) return
  try {
    stats.value = await applyStats()
  } catch (e) {
    /* 统计失败不影响主流程 */
  }
}

// ---------------- 下拉数据 ----------------
const roleOptions = ref([])
const permOptions = ref([])
const userOptions = ref([])

async function loadOptions() {
  const [roles, perms, users] = await Promise.allSettled([allRoles(), listPermissions({}), apiUserOptions()])
  if (roles.status === 'fulfilled') roleOptions.value = roles.value || []
  if (perms.status === 'fulfilled') permOptions.value = perms.value || []
  if (users.status === 'fulfilled') userOptions.value = users.value || []
}

onMounted(async () => {
  load()
  loadStats()
  loadOptions()
  try {
    const dict = await getDicts()
    if (dict?.applyTypes?.length) applyTypes.value = dict.applyTypes
    if (dict?.applyStatuses?.length) applyStatuses.value = dict.applyStatuses
  } catch (e) {
    /* 兜底列表已就绪 */
  }
})

// ---------------- 发起申请 ----------------
const submitVisible = ref(false)
const submitRef = ref(null)
const applyForm = reactive({
  applyType: 1,
  targetRoleId: null,
  targetUserId: null,
  permissionIds: [],
  startTime: '',
  endTime: '',
  reason: ''
})

const applyRules = {
  applyType: [{ required: true, message: '请选择申请类型', trigger: 'change' }],
  targetRoleId: [{ required: true, message: '请选择角色', trigger: 'change' }],
  targetUserId: [{ required: true, message: '请选择用户', trigger: 'change' }],
  permissionIds: [{ required: true, message: '请选择最终权限清单', trigger: 'change' }],
  startTime: [{ required: true, message: '请选择生效时间', trigger: 'change' }],
  endTime: [{ required: true, message: '请选择到期时间', trigger: 'change' }],
  reason: [
    { required: true, message: '请填写申请理由', trigger: 'blur' },
    { max: 500, message: '不超过 500 字', trigger: 'blur' }
  ]
}

function openSubmit() {
  Object.assign(applyForm, {
    applyType: 1,
    targetRoleId: null,
    targetUserId: null,
    permissionIds: [],
    startTime: '',
    endTime: '',
    reason: ''
  })
  submitVisible.value = true
}

async function onSubmit() {
  await submitRef.value.validate()
  submitting.value = true
  try {
    const base = { reason: applyForm.reason }
    let applyNo
    if (applyForm.applyType === 1) {
      applyNo = await submitRoleApply({ ...base, targetRoleId: applyForm.targetRoleId })
    } else if (applyForm.applyType === 4) {
      applyNo = await submitTemporaryApply({
        ...base,
        targetRoleId: applyForm.targetRoleId,
        startTime: applyForm.startTime,
        endTime: applyForm.endTime
      })
    } else if (applyForm.applyType === 2) {
      applyNo = await submitPermissionApply({
        ...base,
        targetRoleId: applyForm.targetRoleId,
        permissionIds: applyForm.permissionIds
      })
    } else {
      applyNo = await submitRecoverApply({
        ...base,
        targetUserId: applyForm.targetUserId,
        targetRoleId: applyForm.targetRoleId
      })
    }
    submitVisible.value = false
    ElMessage.success(`已提交，工单号 ${applyNo}`)
    activeTab.value = 'mine'
    reload()
    loadStats()
  } finally {
    submitting.value = false
  }
}

// ---------------- 审批 ----------------
const auditVisible = ref(false)
const auditRef = ref(null)
const auditRow = ref(null)
const auditForm = reactive({ pass: true, opinion: '' })
const auditRules = {
  pass: [{ required: true, message: '请选择结论', trigger: 'change' }],
  opinion: [
    {
      // 驳回必须填意见：后端 13013 会拒，前端先挡住能少一次往返
      validator: (rule, value, callback) => {
        if (auditForm.pass === false && !value?.trim()) {
          callback(new Error('驳回必须填写理由'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ]
}

function openAudit(row) {
  auditRow.value = row
  auditForm.pass = true
  auditForm.opinion = ''
  auditVisible.value = true
}

async function onAudit() {
  await auditRef.value.validate()
  submitting.value = true
  try {
    await auditApply(auditRow.value.id, { pass: auditForm.pass, opinion: auditForm.opinion })
    ElMessage.success(auditForm.pass ? '已通过，授权已生效' : '已驳回')
    auditVisible.value = false
    load()
    loadStats()
  } finally {
    submitting.value = false
  }
}

// ---------------- 撤销 ----------------
async function onCancel(row) {
  try {
    await ElMessageBox.confirm(`确定撤销工单 ${row.applyNo}？撤销后需要重新提交。`, '撤销工单', {
      type: 'warning',
      confirmButtonText: '撤销',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  await cancelApply(row.id)
  ElMessage.success('已撤销')
  load()
  loadStats()
}

// ---------------- 详情 ----------------
const detailVisible = ref(false)
const detail = ref(null)

async function openDetail(row) {
  detailVisible.value = true
  detail.value = null
  // 详情接口返回 { ...ApplyVO, timeline, canAudit }；这里两段都取，避免字段口径猜错
  const [full, timeline] = await Promise.all([
    getApply(row.id),
    getApplyTimeline(row.id).catch(() => [])
  ])
  detail.value = {
    apply: full || row,
    timeline: timeline || full?.timeline || []
  }
}
</script>

<style scoped>
.stat-row {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.stat-card {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 14px 16px;
}

.stat-card__label {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.stat-card__value {
  margin-top: 6px;
  font-size: 22px;
  font-weight: 600;
  color: var(--el-color-primary);
}

.apply-card {
  border-radius: 8px;
}

.apply-toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 12px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

.code {
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
  color: var(--el-color-primary);
}

.audit-meta {
  background: var(--el-fill-color-lighter);
  border-radius: 6px;
  padding: 10px 12px;
  margin-bottom: 14px;
  font-size: 13px;
  line-height: 1.9;
}

.audit-meta .label {
  color: var(--el-text-color-secondary);
}

.timeline-title {
  margin: 18px 0 12px;
  font-size: 14px;
  color: var(--el-text-color-regular);
}

.timeline-item strong {
  font-weight: 600;
}

.timeline-op {
  margin-left: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.timeline-opinion {
  margin: 4px 0 0;
  color: var(--el-text-color-regular);
  font-size: 13px;
}
</style>
