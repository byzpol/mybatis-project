<!--
  部门管理（成员C · 业务域三）
  ===========================================================================
  部门树是数据权限的骨架：角色的数据范围「本部门 / 本部门及以下」就是靠
  sys_dept.ancestors（如 "0,100,101"）配合 FIND_IN_SET 算出来的，所以
  改父级 = 改了一整棵子树的数据可见范围。

  ⚠️ 删除保护（后端强制）：有子部门 13016 / 有用户 13017 / 同级重名 13018。
     前端先给提示，别让用户点了才被拒。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">部门管理</h1>
        <p class="page-header__desc">
          树形组织结构。改动会直接影响「本部门及以下」数据权限的可见范围，动之前想清楚影响面。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button @click="reload">刷新</el-button>
        <el-button type="primary" @click="openCreate(null)">新增一级部门</el-button>
      </div>
    </div>

    <el-card shadow="never" class="dept-card">
      <el-table
        v-loading="loading"
        :data="rows"
        row-key="id"
        :tree-props="{ children: 'children' }"
        default-expand-all
        border
      >
        <el-table-column prop="deptName" label="部门名称" min-width="240" />
        <el-table-column prop="leader" label="负责人" width="140" />
        <el-table-column prop="phone" label="联系电话" width="150" />
        <el-table-column prop="orderNum" label="排序" width="80" />
        <el-table-column prop="userCount" label="人数" width="80" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'">
              {{ row.status === 1 ? '正常' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openCreate(row)">加子部门</el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="onDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="formVisible" :title="formTitle" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="92px">
        <el-form-item label="上级部门">
          <el-tree-select
            v-model="form.parentId"
            :data="treeForSelect"
            :props="{ label: 'deptName', value: 'id', children: 'children' }"
            check-strictly
            clearable
            placeholder="不选 = 一级部门"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="部门名称" prop="deptName">
          <el-input v-model="form.deptName" placeholder="同级不能重名" />
        </el-form-item>
        <el-form-item label="负责人">
          <el-input v-model="form.leader" />
        </el-form-item>
        <el-form-item label="联系电话">
          <el-input v-model="form.phone" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="form.email" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.orderNum" :min="0" :max="999" />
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

import { deptTree, createDept, updateDept, deleteDept } from '@/api/modules/system'

defineOptions({ name: 'DeptList' })

const loading = ref(false)
const rows = ref([])

async function reload() {
  loading.value = true
  try {
    rows.value = (await deptTree()) || []
  } finally {
    loading.value = false
  }
}
onMounted(reload)

/** 上级下拉：编辑时不能选自己（会形成环），所以把当前节点整枝剪掉 */
const treeForSelect = computed(() => {
  if (!form.id) return rows.value
  const prune = (list) =>
    list
      .filter((n) => n.id !== form.id)
      .map((n) => (n.children?.length ? { ...n, children: prune(n.children) } : n))
  return prune(rows.value)
})

const formRef = ref(null)
const formVisible = ref(false)
const submitting = ref(false)
const form = reactive({
  id: null,
  parentId: null,
  deptName: '',
  leader: '',
  phone: '',
  email: '',
  orderNum: 100,
  status: 1
})

const formTitle = computed(() => (form.id ? '编辑部门' : '新增部门'))
const formRules = {
  deptName: [
    { required: true, message: '请输入部门名称', trigger: 'blur' },
    { max: 50, message: '不超过 50 个字', trigger: 'blur' }
  ]
}

function openCreate(parent) {
  Object.assign(form, {
    id: null,
    parentId: parent?.id ?? null,
    deptName: '',
    leader: '',
    phone: '',
    email: '',
    orderNum: 100,
    status: 1
  })
  formVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    id: row.id,
    parentId: row.parentId || null,
    deptName: row.deptName,
    leader: row.leader || '',
    phone: row.phone || '',
    email: row.email || '',
    orderNum: row.orderNum ?? 100,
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
      await updateDept(form.id, payload)
      ElMessage.success('已保存')
    } else {
      await createDept(payload)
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
      `确定删除部门「${row.deptName}」？有子部门（13016）或部门下还有用户（13017）时会被拒绝。`,
      '删除部门',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }
    )
  } catch (e) {
    return
  }
  await deleteDept(row.id)
  ElMessage.success('已删除')
  reload()
}
</script>

<style scoped>
.dept-card {
  border-radius: 8px;
}

.page-header__actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
</style>
