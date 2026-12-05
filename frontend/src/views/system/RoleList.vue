<!--
  角色权限（成员C · 业务域三）
  ===========================================================================
  角色的三件事：改名字/改状态、配数据范围、配权限清单（授权面板）。
  授权面板用 el-tree 勾选：勾父节点会带子节点，保存时把「全选 + 半选」都提交
  —— 半选的父节点不提交的话，前端菜单树会因为"父节点没权限"而渲染不出来，
  这是 RBAC 树形授权最常见的坑。

  ⚠️ 两条业务规则（后端强制执行，前端只做提示）：
    · 内置 ROLE_ADMIN 的授权清单不可改（13010）、不可删除/停用（13021）；
    · 角色还有用户持有时不可删（13006）。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">角色权限</h1>
        <p class="page-header__desc">
          角色是权限的集合。数据范围决定「能看到哪些行」，权限清单决定「能点哪些按钮、调哪些接口」。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button type="primary" @click="openCreate">新建角色</el-button>
      </div>
    </div>

    <PageTable ref="tableRef" :columns="columns" :request="request" :query-model="query" row-key="id">
      <template #filter>
        <el-input v-model="query.roleName" placeholder="角色名（模糊）" clearable style="width: 180px" />
        <el-input v-model="query.roleCode" placeholder="角色编码（前缀）" clearable style="width: 200px" />
        <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px">
          <el-option label="正常" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
      </template>

      <template #col-status="{ row }">
        <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
          {{ row.status === 1 ? '正常' : '停用' }}
        </el-tag>
      </template>

      <template #col-dataScope="{ row }">
        <el-tag size="small" type="warning" effect="plain">{{ row.dataScopeDesc || row.dataScope }}</el-tag>
      </template>

      <template #col-actions="{ row }">
        <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        <el-button link type="primary" @click="openGrant(row)">授权</el-button>
        <el-button link type="primary" @click="openScope(row)">数据范围</el-button>
        <el-button link :type="row.status === 1 ? 'warning' : 'success'" @click="toggleStatus(row)">
          {{ row.status === 1 ? '停用' : '启用' }}
        </el-button>
        <el-button link type="danger" @click="onDelete(row)">删除</el-button>
      </template>
    </PageTable>

    <!-- 新建 / 编辑 -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑角色' : '新建角色'" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="90px">
        <el-form-item label="角色编码" prop="roleCode">
          <el-input v-model="form.roleCode" placeholder="ROLE_ + 大写字母/下划线，如 ROLE_AUDITOR" />
        </el-form-item>
        <el-form-item label="角色名" prop="roleName">
          <el-input v-model="form.roleName" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="数据范围">
          <el-select v-model="form.dataScope" style="width: 100%">
            <el-option v-for="o in dataScopeOptions" :key="o.code" :label="o.label" :value="o.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :max="999" />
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

    <!-- 授权面板 -->
    <el-dialog v-model="grantVisible" :title="`授权：${grantRole?.roleName || ''}`" width="720px" destroy-on-close>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="勾选父节点会连带子节点；保存时「全选 + 半选」都会提交，否则菜单树会因为父节点缺失而渲染不出来"
        class="grant-tip"
      />
      <div class="grant-toolbar">
        <el-button size="small" @click="expandAll(true)">全部展开</el-button>
        <el-button size="small" @click="expandAll(false)">全部收起</el-button>
        <el-button size="small" @click="checkAll(true)">全选</el-button>
        <el-button size="small" @click="checkAll(false)">清空</el-button>
        <span class="grant-count">已选 {{ checkedCount }} 项</span>
      </div>
      <el-tree
        ref="treeRef"
        :data="permTree"
        :props="{ label: 'permissionName', children: 'children' }"
        node-key="id"
        show-checkbox
        default-expand-all
        class="grant-tree"
        @check="onTreeCheck"
      >
        <template #default="{ data }">
          <span class="grant-node">
            <span>{{ data.permissionName }}</span>
            <code class="grant-code">{{ data.permissionCode }}</code>
            <el-tag size="small" type="info" effect="plain">{{ data.permTypeDesc }}</el-tag>
          </span>
        </template>
      </el-tree>
      <template #footer>
        <el-button @click="grantVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onGrant">保存授权</el-button>
      </template>
    </el-dialog>

    <!-- 数据范围 -->
    <el-dialog v-model="scopeVisible" :title="`数据范围：${scopeRole?.roleName || ''}`" width="480px">
      <el-radio-group v-model="scopeValue" class="scope-group">
        <el-radio v-for="o in dataScopeOptions" :key="o.code" :value="o.code" class="scope-radio">
          {{ o.label }}
        </el-radio>
      </el-radio-group>
      <template #footer>
        <el-button @click="scopeVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSaveScope">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

import PageTable from '@/components/PageTable.vue'
import {
  pageRoles,
  createRole,
  updateRole,
  deleteRole,
  changeRoleStatus,
  getRolePermissionIds,
  grantRolePermissions,
  changeRoleDataScope,
  permissionTree,
  getDicts
} from '@/api/modules/system'

defineOptions({ name: 'RoleList' })

const tableRef = ref(null)
const formRef = ref(null)
const treeRef = ref(null)

const query = reactive({ roleName: '', roleCode: '', status: null })

const columns = [
  { prop: 'id', label: 'ID', width: 70 },
  { prop: 'roleCode', label: '角色编码', minWidth: 170 },
  { prop: 'roleName', label: '角色名', minWidth: 120 },
  { prop: 'dataScope', label: '数据范围', width: 130, slotName: 'col-dataScope' },
  { prop: 'userCount', label: '用户数', width: 90 },
  { prop: 'permissionCount', label: '权限数', width: 90 },
  { prop: 'sort', label: '排序', width: 80 },
  { prop: 'status', label: '状态', width: 90, slotName: 'col-status' },
  { prop: 'actions', label: '操作', width: 230, fixed: 'right', overflowTip: false, slotName: 'col-actions' }
]

function request(params) {
  return pageRoles(params)
}

const dataScopeOptions = ref([
  { code: 1, label: '全部数据' },
  { code: 2, label: '自定义数据' },
  { code: 3, label: '本部门数据' },
  { code: 4, label: '本部门及以下' },
  { code: 5, label: '仅本人数据' }
])

onMounted(async () => {
  // 优先用后端字典（口径以后端为准）；拿不到就用上面这份兜底
  try {
    const dict = await getDicts()
    if (dict?.dataScopes?.length) dataScopeOptions.value = dict.dataScopes
  } catch (e) {
    /* 忽略：兜底列表已就绪 */
  }
})

// ---------------- 新建 / 编辑 ----------------
const formVisible = ref(false)
const submitting = ref(false)
const form = reactive({
  id: null, roleCode: '', roleName: '', description: '', dataScope: 5, sort: 90, status: 1
})

const formRules = {
  roleCode: [
    { required: true, message: '请输入角色编码', trigger: 'blur' },
    { pattern: /^ROLE_[A-Z_]{2,30}$/, message: '格式 ROLE_XXX（只能大写字母与下划线，不能有数字）', trigger: 'blur' }
  ],
  roleName: [{ required: true, message: '请输入角色名', trigger: 'blur' }]
}

function openCreate() {
  Object.assign(form, { id: null, roleCode: '', roleName: '', description: '', dataScope: 5, sort: 90, status: 1 })
  formVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    id: row.id,
    roleCode: row.roleCode,
    roleName: row.roleName,
    description: row.description,
    dataScope: row.dataScope,
    sort: row.sort,
    status: row.status
  })
  formVisible.value = true
}

async function onSubmit() {
  await formRef.value.validate()
  submitting.value = true
  try {
    if (form.id) {
      await updateRole(form.id, { ...form })
      ElMessage.success('已保存')
    } else {
      await createRole({ ...form })
      ElMessage.success('新建成功')
    }
    formVisible.value = false
    tableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}

async function toggleStatus(row) {
  const next = row.status === 1 ? 0 : 1
  await changeRoleStatus(row.id, next)
  ElMessage.success(next === 1 ? '已启用' : '已停用')
  tableRef.value?.refresh()
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除角色「${row.roleName}」？还有用户持有该角色时会被拒绝（13006）。`,
      '删除角色',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  await deleteRole(row.id)
  ElMessage.success('已删除')
  tableRef.value?.refresh()
}

// ---------------- 授权面板 ----------------
const grantVisible = ref(false)
const grantRole = ref(null)
const permTree = ref([])

/** 把后端 tree 拉到本地；父子结构直接给 el-tree 用 */
async function loadPermTree() {
  if (permTree.value.length) return
  permTree.value = (await permissionTree()) || []
}

const checkedCount = ref(0)

function onTreeCheck() {
  const checked = treeRef.value?.getCheckedKeys() || []
  const half = treeRef.value?.getHalfCheckedKeys() || []
  checkedCount.value = checked.length + half.length
}

function expandAll(expand) {
  // el-tree 没有「全部展开」的公开 API，只能遍历内部节点状态
  const nodes = treeRef.value?.store?.nodesMap || {}
  Object.values(nodes).forEach((node) => {
    node.expanded = expand
  })
}

function checkAll(checked) {
  treeRef.value?.setCheckedKeys(checked ? permTree.value.map((n) => n.id) : [])
  onTreeCheck()
}

async function openGrant(row) {
  grantRole.value = row
  grantVisible.value = true
  await loadPermTree()
  const ids = (await getRolePermissionIds(row.id)) || []
  await nextTick()
  treeRef.value?.setCheckedKeys(ids)
  onTreeCheck()
}

async function onGrant() {
  const checked = treeRef.value?.getCheckedKeys() || []
  const half = treeRef.value?.getHalfCheckedKeys() || []
  // 半选的父节点必须一起提交：否则后端只记了子节点权限，前端菜单树渲染时父节点缺失
  const permissionIds = Array.from(new Set([...checked, ...half]))
  submitting.value = true
  try {
    const summary = await grantRolePermissions(grantRole.value.id, permissionIds)
    ElMessage.success(summary || '授权已更新')
    grantVisible.value = false
    tableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}

// ---------------- 数据范围 ----------------
const scopeVisible = ref(false)
const scopeRole = ref(null)
const scopeValue = ref(5)

function openScope(row) {
  scopeRole.value = row
  scopeValue.value = row.dataScope
  scopeVisible.value = true
}

async function onSaveScope() {
  submitting.value = true
  try {
    await changeRoleDataScope(scopeRole.value.id, scopeValue.value)
    ElMessage.success('数据范围已更新')
    scopeVisible.value = false
    tableRef.value?.refresh()
  } finally {
    submitting.value = false
  }
}

/** 供模板里显示"已选 N 项"用（computed 只是为了语义清楚） */
const selectedLabel = computed(() => `${checkedCount.value} 项`)
</script>

<style scoped>
.grant-tip {
  margin-bottom: 10px;
}

.grant-toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}

.grant-count {
  margin-left: auto;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.grant-tree {
  max-height: 46vh;
  overflow: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 8px;
}

.grant-node {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.grant-code {
  color: var(--el-color-primary);
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
}

.scope-group {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.scope-radio {
  margin-right: 0;
}
</style>
