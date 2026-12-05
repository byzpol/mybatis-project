<!--
  用户管理（成员C · 业务域三）
  ===========================================================================
  一条页面把「用户这一生」走完：建号 → 改资料 → 停用/启用 → 重置口令 → 分配角色
  → 删除（逻辑删除，用户名让出来可以重建）→ 批量导入 / 导出 CSV。

  ⚠️ 三个前后端口径必须对齐的点：
    1) 分页参数是 page / size（不是 pageNum / pageSize），传错不报错、只是翻页没反应；
    2) 搜索字段是 username / nickname / phone / status / deptId / roleId，没有 keyword；
    3) 数据权限在**后端**按角色注入（admin 全部 / chief 本部门及以下 / viewer 仅本人），
       前端不做任何筛选 —— 所以同一页在 chief 登录时行数会变少，这是对的，不是 bug。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">用户管理</h1>
        <p class="page-header__desc">
          新建、停用、重置口令、分配角色。列表受数据权限约束：管理员看全部，主编只看本部门及以下。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button :loading="exporting" @click="onExport">导出 CSV</el-button>
        <el-button @click="importVisible = true">批量导入</el-button>
        <el-button type="primary" @click="openCreate">新建用户</el-button>
      </div>
    </div>

    <PageTable
      ref="tableRef"
      :columns="columns"
      :request="request"
      :query-model="query"
      row-key="id"
    >
      <template #filter>
        <el-input v-model="query.username" placeholder="用户名（前缀匹配）" clearable style="width: 180px" />
        <el-input v-model="query.nickname" placeholder="昵称（模糊）" clearable style="width: 160px" />
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px">
          <el-option label="正常" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
        <el-tree-select
          v-model="query.deptId"
          :data="deptOptions"
          :props="{ label: 'deptName', value: 'id', children: 'children' }"
          placeholder="所属部门"
          clearable
          check-strictly
          style="width: 180px"
        />
      </template>

      <template #col-status="{ row }">
        <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
          {{ row.status === 1 ? '正常' : '停用' }}
        </el-tag>
      </template>

      <template #col-roleNames="{ row }">
        {{ row.roleNames || '-' }}
      </template>

      <template #col-actions="{ row }">
        <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        <el-button link type="primary" @click="openRoles(row)">角色</el-button>
        <el-button link type="primary" @click="openResetPwd(row)">重置口令</el-button>
        <el-button link :type="row.status === 1 ? 'warning' : 'success'" @click="toggleStatus(row)">
          {{ row.status === 1 ? '停用' : '启用' }}
        </el-button>
        <el-button link type="danger" @click="onDelete(row)">删除</el-button>
      </template>
    </PageTable>

    <!-- 新建 / 编辑 -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑用户' : '新建用户'" width="560px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="96px">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="form.username" :disabled="!!form.id" placeholder="字母开头，4~20 位字母/数字/下划线" />
        </el-form-item>
        <el-form-item v-if="!form.id" label="初始口令" prop="password">
          <el-input v-model="form.password" type="password" show-password placeholder="8~32 位，需含字母与数字，不能是弱口令" />
        </el-form-item>
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="form.nickname" placeholder="界面显示名" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="form.phone" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="form.email" />
        </el-form-item>
        <el-form-item label="所属部门">
          <el-tree-select
            v-model="form.deptId"
            :data="deptOptions"
            :props="{ label: 'deptName', value: 'id', children: 'children' }"
            check-strictly
            clearable
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="form.roleIds" multiple placeholder="可多选" style="width: 100%">
            <el-option v-for="r in roleOptions" :key="r.id" :label="r.roleName" :value="r.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="正常" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSubmit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 分配角色 -->
    <el-dialog v-model="rolesVisible" title="分配角色" width="480px">
      <p class="tip">全量覆盖：勾选后保存，用户最终只保留这几项角色。</p>
      <el-select v-model="roleIds" multiple placeholder="选择角色" style="width: 100%">
        <el-option v-for="r in roleOptions" :key="r.id" :label="`${r.roleName}（${r.roleCode}）`" :value="r.id" />
      </el-select>
      <template #footer>
        <el-button @click="rolesVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSaveRoles">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置口令 -->
    <el-dialog v-model="pwdVisible" title="重置口令" width="460px">
      <p class="tip">重置后请把新口令线下告知本人；口令要过强度策略，否则后端返回 13026。</p>
      <el-input v-model="newPassword" type="password" show-password placeholder="新口令" />
      <template #footer>
        <el-button @click="pwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSavePassword">确定</el-button>
      </template>
    </el-dialog>

    <!-- 批量导入 -->
    <el-dialog v-model="importVisible" title="批量导入用户（CSV）" width="640px" destroy-on-close>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="首行可以是表头（username,password,nickname,deptId），也可以不写表头按固定顺序取列"
        description="单次最多 500 行；一行出错不影响其它行；500 行大约需要 30 秒以上（逐行加密口令）。"
      />
      <el-input
        v-model="importText"
        type="textarea"
        :rows="10"
        class="import-area"
        placeholder="username,password,nickname,deptId&#10;stu01,Qm7#vLp2Rt9,学生甲,102&#10;stu02,Qm7#vLp2Rt9,学生乙,102"
      />
      <div class="import-actions">
        <input ref="fileRef" type="file" accept=".csv,text/csv" style="display: none" @change="onPickFile" />
        <el-button @click="fileRef?.click()">从文件读取</el-button>
        <span class="tip">也可以直接把 CSV 内容粘到上面。</span>
      </div>

      <div v-if="importResult" class="import-result">
        <el-alert
          :type="importResult.failed ? 'warning' : 'success'"
          :closable="false"
          show-icon
          :title="`成功 ${importResult.success} 条，失败 ${importResult.failed} 条，共 ${importResult.total} 行`"
        />
        <el-table v-if="importResult.errors?.length" :data="importResult.errors" size="small" class="import-errors">
          <el-table-column prop="line" label="行号" width="80" />
          <el-table-column prop="username" label="用户名" width="160" />
          <el-table-column prop="reason" label="失败原因" />
        </el-table>
      </div>

      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
        <el-button type="primary" :loading="importing" @click="onImport">开始导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

import PageTable from '@/components/PageTable.vue'
import {
  pageUsers,
  createUser,
  updateUser,
  changeUserStatus,
  resetUserPassword,
  assignUserRoles,
  getUserRoleIds,
  deleteUser,
  exportUsers,
  importUsers,
  allRoles,
  deptTree
} from '@/api/modules/system'

defineOptions({ name: 'UserList' })

const tableRef = ref(null)
const formRef = ref(null)
const fileRef = ref(null)

/** 查询条件：key 必须是后端 UserQueryDTO 真实存在的字段 */
const query = reactive({
  username: '',
  nickname: '',
  status: null,
  deptId: null
})

const columns = [
  { prop: 'id', label: 'ID', width: 70 },
  { prop: 'username', label: '用户名', minWidth: 130 },
  { prop: 'nickname', label: '昵称', minWidth: 120 },
  { prop: 'deptName', label: '部门', minWidth: 110 },
  { prop: 'roleNames', label: '角色', minWidth: 150, slotName: 'col-roleNames' },
  { prop: 'phone', label: '手机号', minWidth: 120 },
  { prop: 'status', label: '状态', width: 90, slotName: 'col-status' },
  { prop: 'lastLoginTime', label: '最近登录', minWidth: 160 },
  { prop: 'actions', label: '操作', width: 260, fixed: 'right', overflowTip: false, slotName: 'col-actions' }
]

/** PageTable 的 request 契约：(params) => Promise<PageResult> */
function request(params) {
  return pageUsers(params)
}

// ---------------- 下拉数据 ----------------
const roleOptions = ref([])
const deptOptions = ref([])

async function loadOptions() {
  try {
    const [roles, depts] = await Promise.all([
      allRoles(),
      deptTree().catch(() => [])
    ])
    roleOptions.value = roles || []
    deptOptions.value = depts || []
  } catch (e) {
    // 下拉拿不到不该阻塞主表；拦截器已经提示过一次
  }
}
onMounted(loadOptions)

// ---------------- 新建 / 编辑 ----------------
const formVisible = ref(false)
const submitting = ref(false)
const form = reactive({
  id: null,
  username: '',
  password: '',
  nickname: '',
  phone: '',
  email: '',
  deptId: null,
  roleIds: [],
  status: 1
})

const formRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { pattern: /^[A-Za-z][A-Za-z0-9_]{3,19}$/, message: '字母开头，4~20 位字母/数字/下划线', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入初始口令', trigger: 'blur' },
    { min: 8, max: 32, message: '长度 8~32 位', trigger: 'blur' }
  ],
  nickname: [{ required: true, message: '请输入昵称', trigger: 'blur' }]
}

function resetForm() {
  Object.assign(form, {
    id: null, username: '', password: '', nickname: '',
    phone: '', email: '', deptId: null, roleIds: [], status: 1
  })
}

function openCreate() {
  resetForm()
  formVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    id: row.id,
    username: row.username,
    password: '',
    nickname: row.nickname,
    phone: row.phone,
    email: row.email,
    deptId: row.deptId,
    roleIds: row.roleIds || [],
    status: row.status
  })
  formVisible.value = true
}

async function onSubmit() {
  await formRef.value.validate()
  submitting.value = true
  try {
    if (form.id) {
      await updateUser(form.id, {
        nickname: form.nickname,
        phone: form.phone,
        email: form.email,
        deptId: form.deptId,
        status: form.status,
        roleIds: form.roleIds
      })
      ElMessage.success('已保存')
    } else {
      await createUser({
        username: form.username,
        password: form.password,
        nickname: form.nickname,
        phone: form.phone,
        email: form.email,
        deptId: form.deptId,
        status: form.status,
        roleIds: form.roleIds
      })
      ElMessage.success('新建成功')
    }
    formVisible.value = false
    tableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}

// ---------------- 状态 / 口令 / 角色 / 删除 ----------------
async function toggleStatus(row) {
  const next = row.status === 1 ? 0 : 1
  await changeUserStatus(row.id, next)
  ElMessage.success(next === 1 ? '已启用' : '已停用')
  tableRef.value?.refresh()
}

const pwdVisible = ref(false)
const newPassword = ref('')
const pwdTargetId = ref(null)

function openResetPwd(row) {
  pwdTargetId.value = row.id
  newPassword.value = ''
  pwdVisible.value = true
}

async function onSavePassword() {
  if (!newPassword.value) {
    ElMessage.warning('请输入新口令')
    return
  }
  submitting.value = true
  try {
    await resetUserPassword(pwdTargetId.value, newPassword.value)
    ElMessage.success('口令已重置')
    pwdVisible.value = false
  } finally {
    submitting.value = false
  }
}

const rolesVisible = ref(false)
const roleIds = ref([])
const rolesTargetId = ref(null)

async function openRoles(row) {
  rolesTargetId.value = row.id
  // 列表里的 roleIds 是 VO 带出来的，但可能为空；以接口回读为准更稳
  try {
    roleIds.value = (await getUserRoleIds(row.id)) || []
  } catch (e) {
    roleIds.value = row.roleIds || []
  }
  rolesVisible.value = true
}

async function onSaveRoles() {
  submitting.value = true
  try {
    await assignUserRoles(rolesTargetId.value, roleIds.value)
    ElMessage.success('角色已更新')
    rolesVisible.value = false
    tableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除用户「${row.nickname || row.username}」？这是逻辑删除，用户名会改名成 ${row.username}_del_${row.id}，之后可以用同名重建。`,
      '删除用户',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  await deleteUser(row.id)
  ElMessage.success('已删除')
  tableRef.value?.refresh()
}

// ---------------- 导出 ----------------
const exporting = ref(false)

async function onExport() {
  exporting.value = true
  try {
    const blob = await exportUsers({
      username: query.username || undefined,
      nickname: query.nickname || undefined,
      status: query.status ?? undefined,
      deptId: query.deptId ?? undefined
    })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `用户列表_${new Date().toISOString().slice(0, 10)}.csv`
    a.click()
    URL.revokeObjectURL(url)
    ElMessage.success('已开始下载')
  } catch (e) {
    // 后端下载失败会给非 2xx + JSON，被拦截器包成 Error；message 里已有原因
    ElMessage.error(e?.message || '导出失败')
  } finally {
    exporting.value = false
  }
}

// ---------------- 批量导入 ----------------
const importVisible = ref(false)
const importText = ref('')
const importing = ref(false)
const importResult = ref(null)

function onPickFile(event) {
  const file = event.target.files?.[0]
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => {
    // 去掉 Excel 另存 CSV 时带的 BOM，否则第一列列名会变成 "\uFEFFusername"，表头认不出来
    importText.value = String(reader.result || '').replace(/^\uFEFF/, '')
  }
  reader.readAsText(file, 'UTF-8')
  event.target.value = ''
}

async function onImport() {
  if (!importText.value.trim()) {
    ElMessage.warning('请粘贴 CSV 内容或选择文件')
    return
  }
  importing.value = true
  importResult.value = null
  try {
    importResult.value = await importUsers(importText.value)
    const r = importResult.value
    ElMessage.success(`导入完成：成功 ${r.success} 条，失败 ${r.failed} 条`)
    tableRef.value?.refresh()
  } finally {
    importing.value = false
  }
}
</script>

<style scoped>
.tip {
  margin: 0 0 12px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.import-area {
  margin-top: 12px;
  font-family: Consolas, Monaco, monospace;
}

.import-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
}

.import-result {
  margin-top: 14px;
}

.import-errors {
  margin-top: 8px;
}
</style>
