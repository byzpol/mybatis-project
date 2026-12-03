<!--
  个人信息页（F08）
  ===========================================================================
  A 域前端最后一个页面。左边看账号信息，右边改密码。

  ⚠️ 这一页能做什么，由后端接口决定，不是想做什么就做什么：
     · GET /auth/me       → 有，返回 CurrentUserVO
     · PUT /auth/password → 有，改自己的密码
     · 改昵称 / 改头像    → **没有接口**，所以这一页不做"编辑资料"表单。
       做出来点了没反应，比不做更糟（用户会以为是 bug）。

  ⚠️ CurrentUserVO 的实际字段（别照 login 的 LoginVO 抄，两者不一样）：
     userId / username / nickname / avatar / deptId / deptName /
     roles / permissions / superAdmin / dataScope / dataScopeDesc / menus
     **没有 loginTime** —— 那个字段只在 LoginVO 里，刷新后 /auth/me 不带。
     所以这里不显示"最后登录时间"，不是漏做，是接口没有。

  ⚠️ 改密成功后后端**不会**让 Session 失效（只返回一句"请重新登录"）。
     必须自己调 logout() 把用户踢回登录页 —— 否则旧会话还能继续用 30 分钟。
-->
<template>
  <div class="profile">
    <div class="page-header">
      <div class="page-header__left">
        <h1 class="page-header__title">个人信息</h1>
        <p class="page-header__desc">查看当前账号的归属与权限，修改登录密码</p>
      </div>
    </div>

    <el-row :gutter="16">
      <!-- ---------------- 左：账号信息 ---------------- -->
      <el-col :xs="24" :md="9">
        <div class="app-card profile__card">
          <div class="profile__identity">
            <el-avatar :size="64" class="profile__avatar">{{ userStore.avatarText }}</el-avatar>
            <div class="profile__identity-text">
              <div class="profile__nickname">
                {{ userStore.nickname }}
                <el-tag v-if="userStore.isSuperAdmin" type="danger" size="small" effect="plain">
                  超级管理员
                </el-tag>
              </div>
              <div class="profile__username">@{{ info.username || '—' }}</div>
            </div>
          </div>

          <el-divider />

          <el-descriptions :column="1" size="small" border>
            <el-descriptions-item label="用户名">
              {{ info.username || '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="昵称">
              {{ info.nickname || '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="所属部门">
              {{ info.deptName || '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="角色">
              <template v-if="roleLabels.length">
                <el-tag
                  v-for="r in roleLabels"
                  :key="r"
                  size="small"
                  class="profile__role-tag"
                >
                  {{ r }}
                </el-tag>
              </template>
              <span v-else>—</span>
            </el-descriptions-item>
            <el-descriptions-item label="数据范围">
              {{ info.dataScopeDesc || '—' }}
            </el-descriptions-item>
          </el-descriptions>

          <p class="profile__hint">
            昵称、头像由管理员在「用户管理」里维护；本页只支持修改密码。
          </p>
        </div>
      </el-col>

      <!-- ---------------- 右：修改密码 ---------------- -->
      <el-col :xs="24" :md="15">
        <div class="app-card profile__card">
          <h2 class="profile__section-title">修改登录密码</h2>
          <p class="profile__section-desc">
            密码需 8~32 位，同时包含字母与数字；不能是常见弱口令，也不能包含用户名。
          </p>

          <el-form
            ref="formRef"
            :model="form"
            :rules="rules"
            label-width="96px"
            class="profile__form"
            @submit.prevent="handleSubmit"
          >
            <el-form-item label="原密码" prop="oldPassword">
              <el-input
                v-model="form.oldPassword"
                type="password"
                placeholder="请输入当前密码"
                autocomplete="current-password"
                show-password
              />
            </el-form-item>

            <el-form-item label="新密码" prop="newPassword">
              <el-input
                v-model="form.newPassword"
                type="password"
                placeholder="8~32 位，含字母与数字"
                autocomplete="new-password"
                show-password
              />
            </el-form-item>

            <el-form-item label="确认新密码" prop="confirmPassword">
              <el-input
                v-model="form.confirmPassword"
                type="password"
                placeholder="请再次输入新密码"
                autocomplete="new-password"
                show-password
                @keyup.enter="handleSubmit"
              />
            </el-form-item>

            <el-form-item>
              <el-button
                type="primary"
                :loading="loading"
                @click="handleSubmit"
              >
                {{ loading ? '提交中...' : '确认修改' }}
              </el-button>
              <el-button :disabled="loading" @click="resetForm">重 置</el-button>
            </el-form-item>
          </el-form>

          <el-alert type="warning" :closable="false" show-icon>
            <template #title>
              修改成功后当前登录会立即失效，需要用新密码重新登录。
            </template>
          </el-alert>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/store/user'
import { changePassword } from '@/api/modules/auth'

defineOptions({ name: 'Profile' })

const router = useRouter()
const userStore = useUserStore()

const formRef = ref(null)
const loading = ref(false)

/** store 里可能为 null（理论上进得来就一定有，但防御一下，模板里不写 ?.） */
const info = computed(() => userStore.userInfo || {})

/**
 * 角色码 → 中文。
 * 后端返回的是 ROLE_AUTHOR 这类码，直接显示给用户看不懂。
 * 只映射种子里这 4 个；遇到不认识的码就原样显示，不吞掉（方便发现新角色）。
 */
const ROLE_LABELS = {
  ROLE_AUTHOR: '投稿人',
  ROLE_EDITOR: '编辑',
  ROLE_CHIEF: '主编',
  ROLE_ADMIN: '管理员'
}
const roleLabels = computed(() =>
  (info.value.roles || []).map((r) => ROLE_LABELS[r] || r)
)

const form = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
})

/**
 * 校验规则 —— 数值与顺序对齐后端 `AuthServiceImpl#changePassword` + `PasswordPolicyService#validate`：
 *   ① 原密码非空
 *   ② 新密码 8~32，且必须同时含字母与数字（后端正则是 [\x21-\x7E] 可见 ASCII）
 *   ③ 新密码不能与原密码相同
 *   ④ 两次输入一致
 *
 * 弱口令字典（24 条）和"不能包含用户名"这两条**不在这里重复**：
 * 字典同步会漂移（后端一改前端就漏），交给后端拦截并返回具体原因即可。
 * 前端只挡"明显不合格式"的，避免用户白跑一次请求。
 */
const rules = {
  oldPassword: [
    { required: true, message: '请输入原密码', trigger: 'blur' }
  ],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 8, max: 32, message: '长度必须在 8~32 之间', trigger: 'blur' },
    {
      pattern: /^(?=.*[A-Za-z])(?=.*\d)[\x21-\x7E]{8,32}$/,
      message: '必须同时包含字母与数字，且不能含空格或中文',
      trigger: 'blur'
    },
    {
      validator: (rule, value, callback) => {
        if (value && value === form.oldPassword) {
          callback(new Error('新密码不能与原密码相同'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (value !== form.newPassword) {
          callback(new Error('两次输入的密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ]
}

function resetForm() {
  formRef.value?.resetFields()
}

async function handleSubmit() {
  if (loading.value) return // 防连点：改密不是幂等操作

  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return

  loading.value = true
  try {
    await changePassword({
      oldPassword: form.oldPassword,
      newPassword: form.newPassword
    })

    ElMessage.success('密码已修改，请用新密码重新登录')

    // ⚠️ 关键一步：后端只返回提示语，不会让 Session 失效。
    // 不主动登出的话，旧会话还能继续用 30 分钟 —— 等于"改了密码但没生效"。
    // logout 内部是 try/finally（一定会清本地态），服务端 401 时仍会 reject，
    // 这里吞掉即可：反正本地态已经清了，跳登录页是最终结果。
    await userStore.logout().catch(() => {})

    // 带上 redirect 没意义（密码变了，不该再回原页面），直接去登录页
    await router.replace('/login')
  } catch (e) {
    // ⚠️ 不在这里弹错误提示：axios 响应拦截器（F02）已经统一弹过一次。
    //    再弹一次就是同一个错误两条红条。只需收掉 loading 让用户改。
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.profile__card {
  height: 100%;
}

/* ---------------- 左：身份区 ---------------- */
.profile__identity {
  display: flex;
  gap: 16px;
  align-items: center;
  padding: 4px 0 8px;
}

.profile__avatar {
  flex: 0 0 auto;
  font-size: 26px;
  font-weight: 600;
  color: #fff;
  background-color: var(--app-primary);
}

.profile__identity-text {
  min-width: 0;
}

.profile__nickname {
  display: flex;
  gap: 8px;
  align-items: center;
  font-size: 18px;
  font-weight: 600;
  color: var(--app-text-1);
}

.profile__username {
  margin-top: 4px;
  font-size: 13px;
  color: var(--app-text-3);
}

.profile__role-tag {
  margin-right: 6px;
  margin-bottom: 4px;
}

.profile__hint {
  margin: 16px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--app-text-3);
}

/* ---------------- 右：表单区 ---------------- */
.profile__section-title {
  margin: 0 0 6px;
  font-size: 16px;
  font-weight: 600;
  color: var(--app-text-1);
}

.profile__section-desc {
  margin: 0 0 20px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--app-text-3);
}

.profile__form {
  max-width: 460px;
}

/* 窄屏：表单标签收到上方，避免 96px 标签把输入框挤没 */
@media (max-width: 900px) {
  .profile__form :deep(.el-form-item__label) {
    width: auto !important;
    margin-bottom: 4px;
  }

  .profile__form :deep(.el-form-item) {
    flex-direction: column;
    align-items: flex-start;
  }

  .profile__form :deep(.el-form-item__content) {
    width: 100%;
  }
}
</style>
