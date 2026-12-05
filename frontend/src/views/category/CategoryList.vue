<!--
  分类管理（成员B 业务域 · 前端页面由成员C 按后端契约补齐）
  ===========================================================================
  这个页面不是"增删改查"，而是"提交审批"。后端 CategoryServiceImpl 的四个写操作
  （新建 / 编辑 / 删除 / 启停）**全部**只写一条 cms_category_audit_log，
  库里的行一个字节都不动，必须由审批人在「分类审批」页通过后才生效：

    POST   /categories           → 插入行（status=1 待审批）+ 待审批单
    PUT    /categories/{id}      → 只写待审批单（影子实体存快照）
    DELETE /categories/{id}      → 只写待审批单（DELETE 快照）
    POST   /categories/status    → 只写待审批单（changeType 3 启用 / 4 停用）

  ⚠️ 所以页面上不能出现"保存后状态立刻变了"的措辞，一律提示"已提交审批"。

  ⚠️ 两处权限口径容易写错，按后端真实注解来（不是按直觉）：
    · 建/改/删/排序 → @RequirePermission("category:manage")
    · 提交启停 & 审批 → @RequirePermission("category:audit")
    也就是说"提交启用申请"是审核人的动作，只有 manage 的编辑角色做不了，
    按钮上给了 tooltip 说明，而不是让它点了报 403。

  ⚠️ 分类状态是 5 态（不是 0/1）：
    0 草稿 / 1 待审批 / 2 已启用 / 3 已驳回 / 4 已停用
    颜色直接用后端算好的 statusColor，避免前后端两套映射打架。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">分类管理</h1>
        <p class="page-header__desc">
          分类最多 3 级。新建 / 编辑 / 删除 / 启停都会先进入待审批，审批通过才落到分类表上。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button v-if="canManage" type="primary" @click="openCreate(null)">新建根分类</el-button>
        <!--
          成员B 的原始前端是 member-b/ 里的原生控制台（不是 Vue 页面）。
          它已经打进 war 的 /console-b/，请求路径由成员C 适配到统一后端 /api/v1/**，
          鉴权共用同一个 Session —— 这里给一个入口，方便对照验收。
        -->
        <el-button @click="openNativeConsole">成员B原生控制台</el-button>
      </div>
    </div>

    <el-tabs v-model="tab" class="cat-tabs">
      <!-- ==================== 分类树 ==================== -->
      <el-tab-pane label="分类树" name="tree">
        <div class="filter-bar cat-filter">
          <el-input v-model="keyword" placeholder="分类名称 / 编码" clearable style="width: 200px" />
          <el-select v-model="statusFilter" placeholder="状态" clearable style="width: 140px">
            <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
          <el-button :loading="treeLoading" @click="loadTree">刷新</el-button>
          <span class="cat-count">共 {{ flatCount }} 个分类</span>
        </div>

        <el-table
          v-loading="treeLoading"
          :data="treeRows"
          row-key="id"
          border
          stripe
          default-expand-all
          :tree-props="{ children: 'children' }"
        >
          <el-table-column prop="categoryName" label="分类名称" min-width="200" />
          <el-table-column prop="categoryCode" label="分类编码" min-width="170" />
          <el-table-column prop="level" label="层级" width="80" align="center" />
          <el-table-column prop="sortNo" label="排序" width="80" align="center" />
          <el-table-column prop="status" label="状态" width="110" align="center">
            <template #default="{ row }">
              <el-tag :type="row.statusColor || 'info'" size="small" effect="light">
                {{ row.statusDesc || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="isLeaf" label="末级" width="80" align="center">
            <template #default="{ row }">
              <el-tag :type="row.isLeaf === 1 ? 'success' : 'info'" size="small" effect="plain">
                {{ row.isLeaf === 1 ? '是' : '否' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="articleCount" label="文章数" width="90" align="center" />
          <el-table-column prop="description" label="描述" min-width="160" show-overflow-tooltip />
          <el-table-column
            prop="actions"
            label="操作"
            width="230"
            fixed="right"
            :show-overflow-tooltip="false"
          >
            <template #default="{ row }">
              <el-button
                v-if="canManage && row.level < MAX_LEVEL"
                link
                type="primary"
                @click="openCreate(row)"
              >
                加子级
              </el-button>
              <el-button v-if="canManage" link type="primary" :disabled="isPending(row)" @click="openEdit(row)">
                编辑
              </el-button>
              <el-tooltip
                :content="canAudit ? '' : '提交启停申请需要 category:audit 权限'"
                :disabled="canAudit"
                placement="top"
              >
                <span class="cat-action-wrap">
                  <el-button
                    link
                    :type="row.status === 2 ? 'warning' : 'success'"
                    :disabled="!canAudit || !canToggle(row)"
                    @click="openToggle(row)"
                  >
                    {{ row.status === 2 ? '申请停用' : '申请启用' }}
                  </el-button>
                </span>
              </el-tooltip>
              <el-button v-if="canManage" link type="danger" :disabled="isPending(row)" @click="onDelete(row)">
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-alert
          type="info"
          :closable="false"
          show-icon
          class="cat-tip"
          title="「申请启用 / 申请停用」只写审批单，不直接改状态；待审批期间同一分类不能重复提交"
        />
        <p class="cat-muted cat-hint">
          待审批（status=1）的行上编辑 / 删除按钮是灰的：后端 requireNoPendingApply 会直接回 409，
          先让审批人处理掉上一张单子再操作。
        </p>
      </el-tab-pane>

      <!-- ==================== 分类审批 ==================== -->
      <el-tab-pane v-if="canAudit" label="分类审批" name="audit">
        <PageTable ref="auditTableRef" :columns="auditColumns" :request="auditRequest" row-key="id">
          <template #toolbar>
            <el-radio-group v-model="auditScope" @change="onAuditScopeChange">
              <el-radio-button value="pending">待审批</el-radio-button>
              <el-radio-button value="history">审批历史</el-radio-button>
            </el-radio-group>
          </template>

          <template #col-auditResult="{ row }">
            <el-tag :type="auditResultType(row.auditResult)" size="small" effect="light">
              {{ row.auditResultDesc || row.auditResult }}
            </el-tag>
          </template>

          <template #col-changeType="{ row }">
            <el-tag size="small" type="info" effect="plain">
              {{ row.changeTypeDesc || row.changeType }}
            </el-tag>
          </template>

          <template #col-actions="{ row }">
            <template v-if="row.auditResult === 0">
              <el-button link type="success" @click="openHandle(row, true)">通过</el-button>
              <el-button link type="danger" @click="openHandle(row, false)">驳回</el-button>
            </template>
            <span v-else class="cat-muted">已处理</span>
          </template>
        </PageTable>
      </el-tab-pane>
    </el-tabs>

    <!-- 新建 / 编辑 -->
    <el-dialog
      v-model="formVisible"
      :title="form.id ? '编辑分类（提交审批）' : '新建分类（提交审批）'"
      width="520px"
      destroy-on-close
    >
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="cat-tip"
        title="保存后只生成待审批单，审批通过后分类才真正生效"
      />
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="90px">
        <el-form-item label="上级分类">
          <el-input :model-value="parentLabel" disabled />
        </el-form-item>
        <el-form-item label="分类名称" prop="categoryName">
          <el-input v-model="form.categoryName" placeholder="同一父级下不可重名" />
        </el-form-item>
        <el-form-item label="分类编码" prop="categoryCode">
          <el-input v-model="form.categoryCode" placeholder="留空自动生成；只能大写字母/数字/下划线" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortNo" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSubmit">提交审批</el-button>
      </template>
    </el-dialog>

    <!-- 启停申请 -->
    <el-dialog v-model="toggleVisible" title="提交状态变更申请" width="440px">
      <p class="cat-dialog-text">
        分类「<b>{{ toggleRow?.categoryName }}</b>」当前状态：
        <el-tag :type="toggleRow?.statusColor || 'info'" size="small" effect="light">
          {{ toggleRow?.statusDesc }}
        </el-tag>
      </p>
      <el-radio-group v-model="toggleType">
        <el-radio :value="3">申请启用</el-radio>
        <el-radio :value="4">申请停用</el-radio>
      </el-radio-group>
      <p class="cat-muted cat-dialog-text">
        changeType=3 启用 / 4 停用。提交后进入待审批，通过后状态才变。
      </p>
      <template #footer>
        <el-button @click="toggleVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onToggleSubmit">提交</el-button>
      </template>
    </el-dialog>

    <!-- 审批处理 -->
    <el-dialog
      v-model="handleVisible"
      :title="handleApprove ? '通过审批' : '驳回审批'"
      width="480px"
      destroy-on-close
    >
      <p class="cat-dialog-text">
        {{ handleRow?.categoryName }} · {{ handleRow?.changeTypeDesc }} · 申请人
        {{ handleRow?.applicantName || '-' }}
      </p>
      <el-input
        v-model="handleOpinion"
        type="textarea"
        :rows="3"
        maxlength="200"
        show-word-limit
        :placeholder="handleApprove ? '审批意见（可空）' : '驳回理由（建议填写）'"
      />
      <template #footer>
        <el-button @click="handleVisible = false">取消</el-button>
        <el-button
          :type="handleApprove ? 'success' : 'danger'"
          :loading="submitting"
          @click="onHandleSubmit"
        >
          确认{{ handleApprove ? '通过' : '驳回' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

import PageTable from '@/components/PageTable.vue'
import { useUserStore } from '@/store/user'
import { formatDateTime } from '@/utils/format'
import {
  categoryTree,
  createCategory,
  updateCategory,
  deleteCategory,
  submitCategoryStatus,
  pendingCategoryAudits,
  categoryAuditHistory,
  approveCategoryAudit,
  rejectCategoryAudit
} from '@/api/modules/category'

defineOptions({ name: 'CategoryList' })

const MAX_LEVEL = 3

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('category:manage'))
const canAudit = computed(() => userStore.hasPermission('category:audit'))

const tab = ref('tree')

/**
 * 分类状态 5 态。这里只用于查询下拉，展示一律用后端返回的 statusDesc / statusColor。
 */
const statusOptions = [
  { value: 0, label: '草稿' },
  { value: 1, label: '待审批' },
  { value: 2, label: '已启用' },
  { value: 3, label: '已驳回' },
  { value: 4, label: '已停用' }
]

// ---------------- 分类树 ----------------
const treeLoading = ref(false)
const treeData = ref([])
const keyword = ref('')
const statusFilter = ref(null)

/**
 * 取整棵树。
 * ⚠️ /categories/tree 不接受查询参数（后端签名就是无参 listTree），
 *    所以筛选只能在前端做 —— 不要在这里塞 params 假装服务端过滤。
 */
async function loadTree() {
  treeLoading.value = true
  try {
    treeData.value = (await categoryTree()) || []
  } catch (e) {
    treeData.value = []
  } finally {
    treeLoading.value = false
  }
}

/** 命中条件：名称/编码包含关键字 且（没选状态 或 状态相等） */
function hit(node) {
  const kw = keyword.value.trim().toLowerCase()
  const kwOk =
    !kw ||
    String(node.categoryName || '').toLowerCase().includes(kw) ||
    String(node.categoryCode || '').toLowerCase().includes(kw)
  const stOk = statusFilter.value === null || statusFilter.value === '' || node.status === statusFilter.value
  return kwOk && stOk
}

/**
 * 前端过滤：自己没命中但子级命中的节点要保留（否则树会被截断成孤儿子节点）。
 * 自己命中时把整棵子树带出来，符合"找到父级就看全貌"的直觉。
 */
function filterTree(nodes) {
  const out = []
  ;(nodes || []).forEach((node) => {
    const children = filterTree(node.children)
    if (hit(node)) {
      out.push({ ...node, children: node.children || [] })
    } else if (children.length) {
      out.push({ ...node, children })
    }
  })
  return out
}

const treeRows = computed(() => filterTree(treeData.value))

const flatCount = computed(() => {
  let n = 0
  const walk = (list) => {
    ;(list || []).forEach((x) => {
      n += 1
      walk(x.children)
    })
  }
  walk(treeRows.value)
  return n
})

/** 能提交启停的状态：已启用 → 停用；已停用 → 启用。待审批/草稿/已驳回不给点 */
function canToggle(row) {
  return row.status === 2 || row.status === 4
}

/**
 * 待审批 = 已经有一张未处理的审批单。
 * 后端 CategoryServiceImpl.requireNoPendingApply 会拒绝一切后续写操作（409），
 * 所以编辑 / 删除按钮直接灰掉，不让用户白点一次。
 */
function isPending(row) {
  return row.status === 1
}

// ---------------- 新建 / 编辑 ----------------
const formRef = ref(null)
const formVisible = ref(false)
const submitting = ref(false)
const form = reactive({
  id: null,
  parentId: 0,
  parentName: '',
  categoryCode: '',
  categoryName: '',
  sortNo: 0,
  description: ''
})

const formRules = {
  categoryName: [
    { required: true, message: '请输入分类名称', trigger: 'blur' },
    { max: 50, message: '不超过 50 个字符', trigger: 'blur' }
  ],
  categoryCode: [
    {
      pattern: /^[A-Z0-9_]*$/,
      message: '只能包含大写字母、数字和下划线',
      trigger: 'blur'
    }
  ]
}

const parentLabel = computed(() =>
  form.parentId && form.parentId !== 0 ? form.parentName || `ID ${form.parentId}` : '（根分类）'
)

function openCreate(parent) {
  Object.assign(form, {
    id: null,
    parentId: parent?.id ?? 0,
    parentName: parent?.categoryName ?? '',
    categoryCode: '',
    categoryName: '',
    sortNo: 0,
    description: ''
  })
  formVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    id: row.id,
    // ⚠️ 后端 updateCategory 明确拒绝改父级（要级联更新整棵子树），这里只回填展示
    parentId: row.parentId,
    parentName: findNodeName(row.parentId),
    categoryCode: row.categoryCode,
    categoryName: row.categoryName,
    sortNo: row.sortNo,
    description: row.description
  })
  formVisible.value = true
}

function findNodeName(id) {
  let name = ''
  const walk = (list) => {
    ;(list || []).forEach((n) => {
      if (n.id === id) name = n.categoryName
      walk(n.children)
    })
  }
  walk(treeData.value)
  return name
}

async function onSubmit() {
  await formRef.value.validate()
  submitting.value = true
  try {
    const payload = {
      categoryCode: form.categoryCode?.trim() || undefined,
      categoryName: form.categoryName.trim(),
      parentId: form.parentId || 0,
      sortNo: form.sortNo,
      description: form.description
    }
    if (form.id) {
      // 父级不传：后端只接受"与原来相同"，传了不同值会 400
      delete payload.parentId
      await updateCategory(form.id, payload)
      ElMessage.success('已提交编辑申请，等待审批')
    } else {
      const id = await createCategory(payload)
      ElMessage.success(`已提交新建申请（分类 ID ${id}，状态：待审批）`)
    }
    formVisible.value = false
    await loadTree()
    refreshAudit()
  } finally {
    submitting.value = false
  }
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定提交「${row.categoryName}」的删除申请？有子分类或文章时后端会直接拒绝，删除也要审批通过才生效。`,
      '提交删除申请',
      { type: 'warning', confirmButtonText: '提交申请', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  await deleteCategory(row.id)
  ElMessage.success('已提交删除申请，等待审批')
  await loadTree()
  refreshAudit()
}

// ---------------- 启停申请 ----------------
const toggleVisible = ref(false)
const toggleRow = ref(null)
const toggleType = ref(3)

function openToggle(row) {
  toggleRow.value = row
  toggleType.value = row.status === 2 ? 4 : 3
  toggleVisible.value = true
}

async function onToggleSubmit() {
  submitting.value = true
  try {
    await submitCategoryStatus({ id: toggleRow.value.id, changeType: toggleType.value })
    ElMessage.success(`已提交${toggleType.value === 3 ? '启用' : '停用'}申请，等待审批`)
    toggleVisible.value = false
    await loadTree()
    refreshAudit()
  } finally {
    submitting.value = false
  }
}

// ---------------- 分类审批 ----------------
const auditTableRef = ref(null)
const auditScope = ref('pending')

const auditColumns = [
  { prop: 'id', label: '单号', width: 80 },
  { prop: 'categoryName', label: '分类', minWidth: 150 },
  { prop: 'changeType', label: '变更类型', width: 110, slotName: 'col-changeType' },
  { prop: 'applicantName', label: '申请人', width: 110 },
  { prop: 'applyTime', label: '申请时间', width: 170, formatter: (row) => formatDateTime(row.applyTime) },
  { prop: 'auditResult', label: '审批结果', width: 110, slotName: 'col-auditResult' },
  { prop: 'approverName', label: '审批人', width: 110 },
  { prop: 'auditOpinion', label: '意见', minWidth: 140 },
  { prop: 'auditTime', label: '审批时间', width: 170, formatter: (row) => formatDateTime(row.auditTime) },
  { prop: 'actions', label: '操作', width: 130, fixed: 'right', overflowTip: false, slotName: 'col-actions' }
]

/**
 * ⚠️ 用同一个函数按 auditScope 分流，而不是绑两个 PageTable：
 *    PageTable 在 fetch 时读 props.request，所以切 tab 后再 refresh() 就会走新接口。
 */
function auditRequest(params) {
  return auditScope.value === 'pending' ? pendingCategoryAudits(params) : categoryAuditHistory(params)
}

function onAuditScopeChange() {
  auditTableRef.value?.reload()
}

function refreshAudit() {
  if (canAudit.value) auditTableRef.value?.refresh()
}

function auditResultType(code) {
  return { 0: 'warning', 1: 'success', 2: 'danger' }[code] || 'info'
}

const handleVisible = ref(false)
const handleRow = ref(null)
const handleApprove = ref(true)
const handleOpinion = ref('')

function openHandle(row, approve) {
  handleRow.value = row
  handleApprove.value = approve
  handleOpinion.value = ''
  handleVisible.value = true
}

async function onHandleSubmit() {
  submitting.value = true
  try {
    const data = { logId: handleRow.value.id, opinion: handleOpinion.value || undefined }
    if (handleApprove.value) {
      await approveCategoryAudit(data)
      ElMessage.success('已通过')
    } else {
      await rejectCategoryAudit(data)
      ElMessage.success('已驳回')
    }
    handleVisible.value = false
    await loadTree() // 通过后分类真的变了，树要重取
    auditTableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  loadTree()
})

/**
 * 打开成员B 的原生控制台。
 * ⚠️ URL 用 import.meta.env.BASE_URL 拼，不要写死 /cms-mis/ ——
 *    换 context path 部署时（vite base 一改）这条链接就废。
 */
function openNativeConsole() {
  window.open(`${import.meta.env.BASE_URL}console-b/index.html`, '_blank', 'noopener')
}
</script>

<style scoped>
.cat-tabs {
  margin-top: 4px;
}

.cat-filter {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.cat-count {
  margin-left: auto;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.cat-tip {
  margin-top: 12px;
}

.cat-dialog-text {
  margin: 0 0 12px;
  line-height: 1.7;
}

.cat-muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

/* el-tooltip 包 disabled 的按钮时要用 span 包一层，否则 tooltip 不触发 */
.cat-action-wrap {
  display: inline-block;
}
</style>
