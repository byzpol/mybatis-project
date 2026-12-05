<!--
  标签管理（成员B 业务域 · 前端页面由成员C 按后端契约补齐）
  ===========================================================================
  标签和分类是两套完全不同的口径，别混：

    · 分类 = 5 态 + 走审批（写操作全是"提交申请"）
    · 标签 = 2 态（0 停用 / 1 启用）+ 直接生效（没有审批）

  ⚠️ 状态字段同名但取值域不同：
      分类用 changeType（3 启用 / 4 停用），标签直接用 status（0 / 1）。
      这里 PUT /tags/status 的 body 是 {id, status}，写错成 changeType 会 400。

  ⚠️ 删除受保护：仍被文章引用时 TagServiceImpl.deleteTag 直接拒（不是逻辑删），
     按钮照点，让后端给出人话错误比前端静默禁用更好（前端并不知道真实引用数）。

  ⚠️ 打标是**覆盖式**：PUT /tags/articles/{articleId} 提交的 tagIds 就是最终结果，
     没提交的会被解绑。所以对话框里必须先"加载当前标签"再勾选，
     否则一保存就把文章原有标签全清了。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">标签管理</h1>
        <p class="page-header__desc">
          标签直接生效、不走审批。停用的标签不再对外展示，但仍保留与文章的关联。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button v-if="canManage" type="primary" @click="openCreate">新建标签</el-button>
        <el-button v-if="canManage" @click="openBind">文章打标</el-button>
      </div>
    </div>

    <PageTable ref="tableRef" :columns="columns" :request="request" :query-model="query" show-index>
      <template #filter>
        <el-input v-model="query.tagName" placeholder="标签名（模糊）" clearable style="width: 200px" />
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
      </template>

      <template #col-status="{ row }">
        <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small" effect="light">
          {{ row.statusDesc || (row.status === 1 ? '启用' : '停用') }}
        </el-tag>
      </template>

      <template #col-useCount="{ row }">
        <span>{{ row.useCount ?? 0 }}</span>
      </template>

      <template #col-actions="{ row }">
        <template v-if="canManage">
          <el-button link type="primary" @click="openEdit(row)">重命名</el-button>
          <el-button link :type="row.status === 1 ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 1 ? '停用' : '启用' }}
          </el-button>
          <el-button link type="danger" @click="onDelete(row)">删除</el-button>
        </template>
        <span v-else class="tag-muted">只读</span>
      </template>
    </PageTable>

    <!-- 新建 / 重命名 -->
    <el-dialog v-model="formVisible" :title="form.id ? '重命名标签' : '新建标签'" width="440px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="80px">
        <el-form-item label="标签名" prop="tagName">
          <el-input v-model="form.tagName" placeholder="同名标签会被拒绝" @keyup.enter="onSubmit" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSubmit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 文章打标（覆盖式） -->
    <el-dialog v-model="bindVisible" title="文章打标" width="560px" destroy-on-close>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="tag-tip"
        title="覆盖式保存：提交的标签就是最终结果，未勾选的会被解绑"
      />
      <el-form label-width="80px">
        <el-form-item label="文章 ID">
          <el-input-number v-model="bindArticleId" :min="1" :controls="false" style="width: 160px" />
          <el-button class="tag-load-btn" :loading="bindLoading" @click="loadArticleTags">加载当前标签</el-button>
        </el-form-item>
        <el-form-item label="标签">
          <el-select
            v-model="bindTagIds"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            placeholder="选择标签（只列启用中的）"
            style="width: 100%"
          >
            <el-option
              v-for="t in allTags"
              :key="t.id"
              :label="t.status === 1 ? t.tagName : `${t.tagName}（已停用）`"
              :value="t.id"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <p class="tag-muted">
        当前已选 {{ bindTagIds.length }} 个；上次加载到的：{{ bindLoadedNames || '（未加载）' }}
      </p>
      <template #footer>
        <el-button @click="bindVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onBindSubmit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

import PageTable from '@/components/PageTable.vue'
import { useUserStore } from '@/store/user'
import { formatDateTime } from '@/utils/format'
import {
  pageTags,
  createTag,
  updateTag,
  deleteTag,
  changeTagStatus,
  listArticleTags,
  bindArticleTags
} from '@/api/modules/category'

defineOptions({ name: 'TagList' })

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('category:manage'))

const tableRef = ref(null)
const query = reactive({ tagName: '', status: null })

const columns = [
  { prop: 'tagName', label: '标签名', minWidth: 160 },
  { prop: 'status', label: '状态', width: 100, slotName: 'col-status' },
  { prop: 'useCount', label: '引用数', width: 100, align: 'center', slotName: 'col-useCount' },
  { prop: 'createTime', label: '创建时间', width: 180, formatter: (row) => formatDateTime(row.createTime) },
  { prop: 'updateTime', label: '更新时间', width: 180, formatter: (row) => formatDateTime(row.updateTime) },
  { prop: 'actions', label: '操作', width: 200, fixed: 'right', overflowTip: false, slotName: 'col-actions' }
]

function request(params) {
  return pageTags(params)
}

// ---------------- 新建 / 重命名 ----------------
const formRef = ref(null)
const formVisible = ref(false)
const submitting = ref(false)
const form = reactive({ id: null, tagName: '' })

const formRules = {
  tagName: [
    { required: true, message: '请输入标签名', trigger: 'blur' },
    { max: 50, message: '不超过 50 个字符', trigger: 'blur' }
  ]
}

function openCreate() {
  Object.assign(form, { id: null, tagName: '' })
  formVisible.value = true
}

function openEdit(row) {
  Object.assign(form, { id: row.id, tagName: row.tagName })
  formVisible.value = true
}

async function onSubmit() {
  await formRef.value.validate()
  submitting.value = true
  try {
    const name = form.tagName.trim()
    if (form.id) {
      await updateTag(form.id, { tagName: name })
      ElMessage.success('已重命名')
    } else {
      await createTag({ tagName: name })
      ElMessage.success('新建成功')
    }
    formVisible.value = false
    tableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}

/** 启停是直接生效的：body = {id, status}，不是 changeType */
async function toggleStatus(row) {
  const next = row.status === 1 ? 0 : 1
  await changeTagStatus(row.id, next)
  ElMessage.success(next === 1 ? '已启用' : '已停用')
  tableRef.value?.refresh()
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除标签「${row.tagName}」？仍被文章引用时后端会拒绝并给出引用数。`,
      '删除标签',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  await deleteTag(row.id)
  ElMessage.success('已删除')
  tableRef.value?.refresh()
}

// ---------------- 文章打标 ----------------
const bindVisible = ref(false)
const bindLoading = ref(false)
const bindArticleId = ref(null)
const bindTagIds = ref([])
const bindLoadedNames = ref('')
const allTags = ref([])

async function loadAllTags() {
  // 只列启用中的（停用标签不该再被打到新文章上）；后端单页上限 100
  const res = await pageTags({ page: 1, size: 100, status: 1 })
  allTags.value = res?.records ?? []
}

async function openBind() {
  bindVisible.value = true
  bindArticleId.value = null
  bindTagIds.value = []
  bindLoadedNames.value = ''
  if (!allTags.value.length) {
    try {
      await loadAllTags()
    } catch (e) {
      /* 忽略：下拉为空时用户仍可输入文章 ID 加载 */
    }
  }
}

async function loadArticleTags() {
  if (!bindArticleId.value) {
    ElMessage.warning('先填文章 ID')
    return
  }
  bindLoading.value = true
  try {
    const list = (await listArticleTags(bindArticleId.value)) || []
    bindTagIds.value = list.map((t) => t.id)
    bindLoadedNames.value = list.length ? list.map((t) => t.tagName).join('、') : '（无标签）'
    // 文章身上可能挂着已停用的标签：它们不在启用列表里，补进去免得保存时被动解绑
    const disabled = []
    list.forEach((t) => {
      if (!allTags.value.some((x) => x.id === t.id)) allTags.value.push(t)
      if (t.status !== 1) disabled.push(t.tagName)
    })
    if (disabled.length) {
      // 后端 requireTagsUsable 会直接拒（12005），提前说清楚比让人点保存吃一次错好
      ElMessage.warning(`该文章上有已停用的标签：${disabled.join('、')}，保留它们保存会被拒绝`)
    }
  } finally {
    bindLoading.value = false
  }
}

async function onBindSubmit() {
  if (!bindArticleId.value) {
    ElMessage.warning('先填文章 ID')
    return
  }
  submitting.value = true
  try {
    /*
     * ⚠️ 返回的是"文章最终有几个标签"，不是"变更了几条"：
     *    TagServiceImpl.bindArticleTags 结尾 `return desired.size()`。
     *    早先这里写成"实际变更 N 条关联"，清空场景下会显示"变更 0 条"却真的删了三条。
     */
    const total = await bindArticleTags(bindArticleId.value, bindTagIds.value)
    ElMessage.success(
      typeof total === 'number' ? `已保存，该文章当前共 ${total} 个标签` : '已保存'
    )
    bindVisible.value = false
    tableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.tag-tip {
  margin-bottom: 12px;
}

.tag-load-btn {
  margin-left: 12px;
}

.tag-muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
