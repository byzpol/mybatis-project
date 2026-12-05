<!--
  导出任务中心（成员C · 业务域三）
  ===========================================================================
  导出为什么不做成"点一下就等"：用户导出要查几千行、日志导出要扫几十万条，
  同步做的话接口会阻塞几十秒甚至超时。所以做成任务：
    提交 → 返回任务号 → 后台线程写文件 → 前端轮询进度 → 完成后下载。

  状态：0 排队 / 1 执行中 / 2 成功 / 3 失败 / 4 已过期（定时清理）
  线程池是有界的（池 2 / 队列 100），满了直接拒绝并提示"稍后再试" ——
  无界队列会把内存吃光，这是导出类功能最典型的翻车方式。

  ⚠️ 下载失败时后端返回 **401/403/400 + JSON**（不是 HTTP 200 + 业务码）：
     否则浏览器会把错误 JSON 存成 .csv。所以这里 silent + 自己读 blob 里的 message。
-->
<template>
  <div>
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">导出任务</h1>
        <p class="page-header__desc">
          导出在后台执行，进度是已写行数的真实值。任务文件默认保留 24 小时，过期由定时任务清理。
        </p>
      </div>
      <div class="page-header__actions">
        <el-switch v-model="autoRefresh" active-text="自动刷新" @change="onAutoRefreshChange" />
        <el-button @click="load">刷新</el-button>
        <el-button @click="onCleanup">清理过期</el-button>
        <el-button type="primary" @click="openSubmit">新建导出</el-button>
      </div>
    </div>

    <el-card shadow="never" class="task-card">
      <el-table v-loading="loading" :data="rows" border>
        <el-table-column prop="taskNo" label="任务号" width="210">
          <template #default="{ row }">
            <code class="code">{{ row.taskNo }}</code>
          </template>
        </el-table-column>
        <el-table-column prop="taskTypeDesc" label="类型" width="120" />
        <el-table-column prop="taskName" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)">{{ row.statusDesc }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="进度" width="180">
          <template #default="{ row }">
            <el-progress
              v-if="row.status === 0 || row.status === 1"
              :percentage="row.progress || 0"
              :stroke-width="10"
            />
            <span v-else-if="row.status === 2">{{ row.totalRows ?? '-' }} 行</span>
            <span v-else class="muted">{{ row.errorMsg || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="requesterName" label="发起人" width="110" />
        <el-table-column prop="createTime" label="提交时间" width="170" />
        <el-table-column prop="expireTime" label="过期时间" width="170" />
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="row.status !== 2" @click="onDownload(row)">下载</el-button>
            <el-button link type="danger" @click="onDelete(row)">删除</el-button>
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

    <el-dialog v-model="submitVisible" title="新建导出任务" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="导出内容" prop="taskType">
          <el-radio-group v-model="form.taskType">
            <el-radio :value="1">用户列表</el-radio>
            <el-radio :value="2">操作日志</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="任务名称">
          <el-input v-model="form.taskName" placeholder="便于识别的名字，可留空" />
        </el-form-item>
      </el-form>
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="任务提交后立即返回，实际导出在后台执行；完成后在列表里点「下载」"
      />
      <template #footer>
        <el-button @click="submitVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="onSubmit">提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'

import {
  pageExportTasks,
  submitExportTask,
  deleteExportTask,
  cleanupExportTasks,
  downloadExportTask
} from '@/api/modules/approval'

defineOptions({ name: 'ExportTaskList' })

const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const loading = ref(false)
const submitting = ref(false)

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

async function load() {
  loading.value = true
  try {
    const res = await pageExportTasks({ page: page.value, size: size.value })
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

// ---------------- 自动轮询 ----------------
/**
 * 有任务在跑时才轮询：全部完成就停，避免空转打接口。
 * 每 2 秒一次 —— 后台单文件导出通常几秒内完成，2 秒既及时又不吵。
 */
const autoRefresh = ref(true)
let timer = null

function hasRunning() {
  return rows.value.some((r) => r.status === 0 || r.status === 1)
}

function startTimer() {
  stopTimer()
  timer = setInterval(async () => {
    if (!autoRefresh.value || !hasRunning()) return
    await load()
  }, 2000)
}

function stopTimer() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

function onAutoRefreshChange(v) {
  if (v) startTimer()
  else stopTimer()
}

onMounted(async () => {
  await load()
  startTimer()
})

onBeforeUnmount(stopTimer)

// ---------------- 新建 ----------------
const submitVisible = ref(false)
const formRef = ref(null)
const form = reactive({ taskType: 1, taskName: '' })
const rules = {
  taskType: [{ required: true, message: '请选择导出内容', trigger: 'change' }]
}

function openSubmit() {
  form.taskType = 1
  form.taskName = ''
  submitVisible.value = true
}

async function onSubmit() {
  await formRef.value.validate()
  submitting.value = true
  try {
    const taskNo = await submitExportTask({ taskType: form.taskType, taskName: form.taskName || undefined })
    submitVisible.value = false
    ElMessage.success(`已提交，任务号 ${taskNo}`)
    reload()
  } finally {
    submitting.value = false
  }
}

// ---------------- 下载 / 删除 / 清理 ----------------
async function onDownload(row) {
  try {
    const blob = await downloadExportTask(row.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = row.fileName || `${row.taskNo}.csv`
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    // 后端下载失败给的是 4xx + JSON，拦截器已 silent，这里把 blob 里的 message 读出来
    let msg = '下载失败'
    const data = e?.response?.data
    if (data instanceof Blob) {
      try {
        const text = await data.text()
        msg = JSON.parse(text)?.message || msg
      } catch (err) {
        /* 保持兜底文案 */
      }
    } else if (e?.message) {
      msg = e.message
    }
    ElMessage.error(msg)
  }
}

async function onDelete(row) {
  try {
    await ElMessageBox.confirm(`确定删除任务 ${row.taskNo}？磁盘上的文件也会一起删掉。`, '删除任务', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消'
    })
  } catch (e) {
    return
  }
  await deleteExportTask(row.id)
  ElMessage.success('已删除')
  load()
}

async function onCleanup() {
  try {
    const count = await cleanupExportTasks()
    ElMessage.success(`本次清理 ${count ?? 0} 项（过期任务 + 孤儿文件）`)
    load()
  } catch (e) {
    /* 拦截器已提示 */
  }
}
</script>

<style scoped>
.task-card {
  border-radius: 8px;
}

.page-header__actions {
  display: flex;
  gap: 10px;
  align-items: center;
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

.muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
