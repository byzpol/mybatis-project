<!--
  权限点管理（成员C · 业务域三）
  ===========================================================================
  权限点是 RBAC 的叶子：菜单（1）/ 按钮（2）/ 接口（3）三层，用 parentId 组成树。
  这一页直接操作它 —— 加一个菜单、给菜单挂按钮/接口、改编码、删掉不用的。

  ⚠️ 三条硬规则（后端校验，前端只做提示）：
    · permissionCode 必须 `^[a-z][a-z0-9]*(:[a-z][a-zA-Z0-9]*){1,3}$`
      —— 每段小写字母开头，写成 qa:menu:123 会被 400 拦掉；
    · 有子节点不可删（13020）；被角色引用不可删（10004）；内置不可删（13021）；
    · 权限点是**树**，本页用 el-table 的树形表格（row-key + children），不用 el-tree —
      因为要同时看编码、路径、方法这几列，纯树看不全。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">权限点</h1>
        <p class="page-header__desc">
          菜单 / 按钮 / 接口三层权限点。接口级权限点由后端 @RequirePermission 校验，删改前先想清楚谁在用它。
        </p>
      </div>
      <div class="page-header__actions">
        <el-input v-model="params.keyword" placeholder="编码或名称关键字" clearable style="width: 200px" @clear="reload" @keyup.enter="reload" />
        <el-select v-model="params.permType" placeholder="类型" clearable style="width: 120px" @change="reload">
          <el-option v-for="o in permTypeOptions" :key="o.code" :label="o.label" :value="o.code" />
        </el-select>
        <el-button @click="reload">查询</el-button>
        <el-button type="primary" @click="openCreate(null)">新增顶级</el-button>
      </div>
    </div>

    <el-card shadow="never" class="perm-card">
      <el-table
        v-loading="loading"
        :data="rows"
        row-key="id"
        :tree-props="{ children: 'children' }"
        default-expand-all
        border
      >
        <el-table-column prop="permissionName" label="权限名" min-width="200" />
        <el-table-column prop="permissionCode" label="编码" min-width="200">
          <template #default="{ row }">
            <code class="code">{{ row.permissionCode }}</code>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="permTypeTag(row.permType)" effect="plain">{{ row.permTypeDesc }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="path" label="路径" min-width="180" show-overflow-tooltip />
        <el-table-column prop="httpMethod" label="方法" width="90" />
        <el-table-column prop="sort" label="排序" width="80" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openCreate(row)">加子项</el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="onDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="formVisible" :title="formTitle" width="560px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="96px">
        <el-form-item label="上级权限">
          <el-tree-select
            v-model="form.parentId"
            :data="treeForSelect"
            :props="{ label: 'permissionName', value: 'id', children: 'children' }"
            check-strictly
            clearable
            placeholder="不选 = 顶级"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="权限名" prop="permissionName">
          <el-input v-model="form.permissionName" placeholder="如：用户列表" />
        </el-form-item>
        <el-form-item label="权限编码" prop="permissionCode">
          <el-input v-model="form.permissionCode" placeholder="如 system:user:list（小写字母开头）" />
        </el-form-item>
        <el-form-item label="类型" prop="permType">
          <el-radio-group v-model="form.permType">
            <el-radio v-for="o in permTypeOptions" :key="o.code" :value="o.code">{{ o.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="路径">
          <el-input v-model="form.path" placeholder="菜单填前端路由，接口填 /api/v1/xxx" />
        </el-form-item>
        <el-form-item label="HTTP 方法">
          <el-select v-model="form.httpMethod" clearable placeholder="接口类才需要" style="width: 100%">
            <el-option v-for="m in ['GET', 'POST', 'PUT', 'DELETE', 'PATCH']" :key="m" :label="m" :value="m" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :max="9999" />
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
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

import {
  permissionTree,
  createPermission,
  updatePermission,
  deletePermission,
  getDicts
} from '@/api/modules/system'

defineOptions({ name: 'PermissionList' })

const loading = ref(false)
const rows = ref([])
const params = reactive({ keyword: '', permType: null })

const permTypeOptions = ref([
  { code: 1, label: '菜单' },
  { code: 2, label: '按钮' },
  { code: 3, label: '接口' }
])

function permTypeTag(t) {
  return t === 1 ? 'primary' : t === 2 ? 'warning' : 'success'
}

async function reload() {
  loading.value = true
  try {
    rows.value = (await permissionTree({
      keyword: params.keyword || undefined,
      permType: params.permType ?? undefined
    })) || []
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  reload()
  try {
    const dict = await getDicts()
    if (dict?.permTypes?.length) permTypeOptions.value = dict.permTypes
  } catch (e) {
    /* 兜底列表已就绪 */
  }
})

/** 上级下拉：不能把"自己"选成自己的父级，所以编辑时把当前节点整枝剪掉 */
const treeForSelect = computed(() => {
  if (!form.id) return rows.value
  const prune = (list) =>
    list
      .filter((n) => n.id !== form.id)
      .map((n) => (n.children?.length ? { ...n, children: prune(n.children) } : n))
  return prune(rows.value)
})

// ---------------- 表单 ----------------
const formRef = ref(null)
const formVisible = ref(false)
const submitting = ref(false)
const form = reactive({
  id: null,
  parentId: null,
  permissionName: '',
  permissionCode: '',
  permType: 2,
  path: '',
  httpMethod: '',
  sort: 100,
  status: 1
})

const formTitle = computed(() => (form.id ? '编辑权限点' : '新增权限点'))

const formRules = {
  permissionName: [{ required: true, message: '请输入权限名', trigger: 'blur' }],
  permissionCode: [
    { required: true, message: '请输入权限编码', trigger: 'blur' },
    {
      pattern: /^[a-z][a-z0-9]*(:[a-z][a-zA-Z0-9]*){1,3}$/,
      message: '格式如 system:user:list（每段小写字母开头，2~4 段）',
      trigger: 'blur'
    }
  ],
  permType: [{ required: true, message: '请选择类型', trigger: 'change' }]
}

function openCreate(parent) {
  Object.assign(form, {
    id: null,
    parentId: parent?.id ?? null,
    permissionName: '',
    permissionCode: '',
    permType: parent ? 2 : 1,
    path: '',
    httpMethod: '',
    sort: 100,
    status: 1
  })
  formVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    id: row.id,
    parentId: row.parentId || null,
    permissionName: row.permissionName,
    permissionCode: row.permissionCode,
    permType: row.permType,
    path: row.path || '',
    httpMethod: row.httpMethod || '',
    sort: row.sort ?? 100,
    status: row.status
  })
  formVisible.value = true
}

async function onSubmit() {
  await formRef.value.validate()
  submitting.value = true
  const payload = { ...form, parentId: form.parentId ?? 0 }
  try {
    if (form.id) {
      await updatePermission(form.id, payload)
      ElMessage.success('已保存')
    } else {
      await createPermission(payload)
      ElMessage.success('新增成功')
    }
    formVisible.value = false
    reload()
  } finally {
    submitting.value = false
  }
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除权限点「${row.permissionName}（${row.permissionCode}）」？有子节点或被角色引用时会被拒绝。`,
      '删除权限点',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  await deletePermission(row.id)
  ElMessage.success('已删除')
  reload()
}
</script>

<style scoped>
.perm-card {
  border-radius: 8px;
}

.code {
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
  color: var(--el-color-primary);
}

.page-header__actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
</style>
