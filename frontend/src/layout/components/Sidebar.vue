<!--
  左侧导航（F03 建，F09 重做视觉与结构）
  ---
  【为什么改成平铺】
  F03 的版本把所有菜单塞进 el-sub-menu（可折叠分组）。
  但 A 只负责「文章域」一个分组，合并工程里其余模块（分类/标签/用户/角色/日志/报表）
  分别归 B/C/D —— 这轮按"谁负责就展示谁"把这些入口撤掉后，
  侧边栏只剩一个分组、展开后 3 项，折叠再展开的交互纯属多余步骤，视觉上也很空。

  所以改成：**分组标题（小字号、不可点）+ 平铺菜单项**。
  将来 B/C/D 把自己的路由加回来时，会自动多出一个分组标题，结构天然支持。

  【菜单从哪来】
  仍然从路由表推导（读 router.options.routes 里 '/' 的子路由），不另建菜单配置 ——
  两套配置必然有一天对不上。过滤三层：没 title 的、meta.hidden 的、权限不通过的。
-->
<template>
  <div class="sidebar">
    <!-- 品牌区：logo 用 CSS 画，不引图片（满足"无外链资源"要求） -->
    <div class="sidebar__brand">
      <div class="sidebar__logo" aria-hidden="true">
        <span>C</span>
      </div>
      <transition name="sidebar-fade">
        <div v-show="!collapse" class="sidebar__brand-text">
          <span class="sidebar__title">CMS</span>
          <span class="sidebar__subtitle">内容管理系统</span>
        </div>
      </transition>
    </div>

    <el-scrollbar class="sidebar__scroll">
      <div class="sidebar__nav">
        <!-- 每个分组独立一个 el-menu：
             把分组标题写在 el-menu 外面，而不是往 menu 里插 div ——
             ElMenu 的插槽只认 ElMenuItem / ElSubMenu，混入其他节点会有 Vue 警告 -->
        <div v-for="group in menuGroups" :key="group.name || '__ungrouped__'" class="sidebar__group">
          <div v-show="!collapse && group.name" class="sidebar__group-label">
            {{ group.name }}
          </div>

          <el-menu
            :default-active="activeMenu"
            :collapse="collapse"
            :collapse-transition="false"
            router
          >
            <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path">
              <el-icon><component :is="item.icon" /></el-icon>
              <template #title>{{ item.title }}</template>
            </el-menu-item>
          </el-menu>
        </div>
      </div>
    </el-scrollbar>

    <!-- 底部：版本与折叠态提示。折叠时只留一个小圆点，不占空间 -->
    <div class="sidebar__footer">
      <template v-if="!collapse">
        <span class="sidebar__version">v1.0</span>
        <span class="sidebar__footer-dot" aria-hidden="true"></span>
        <span class="sidebar__footer-text">课程项目</span>
      </template>
      <span v-else class="sidebar__footer-dot" aria-hidden="true"></span>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/store/user'
// 图标显式 import：按需引入模式下不会自动注入（@element-plus/icons-vue 是独立包）。
// 用"名字 → 组件"映射表，路由 meta.icon 里只存字符串，路由表保持纯数据。
import {
  Document,
  EditPen,
  Stamp,
  Files,
  PriceTag,
  User,
  Key,
  Tickets,
  DataLine
} from '@element-plus/icons-vue'

defineProps({
  /** 是否折叠（由 AppLayout 统一控制：窗口变窄自动折叠、点按钮手动折叠） */
  collapse: {
    type: Boolean,
    default: false
  }
})

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

/**
 * 图标映射。
 * 后 6 个（Files/PriceTag/User/Key/Tickets/DataLine）当前没有路由在用 ——
 * B/C/D 把自己的模块加回来时会用到，先留在这里，避免那时再改 import。
 */
const ICONS = { Document, EditPen, Stamp, Files, PriceTag, User, Key, Tickets, DataLine }

/** 默认图标：路由 meta.icon 写了但映射表里没有时兜底，避免菜单项缺图标导致文字错位 */
const FALLBACK_ICON = Document

/** 当前高亮项：菜单项与路由路径一一对应，直接用 route.path */
const activeMenu = computed(() => route.path)

/**
 * 菜单数据：从路由表推导。
 * 过滤规则（三层）：① 没 meta.title 的不要 ② meta.hidden 的不要 ③ 权限不通过的不要
 */
const menuGroups = computed(() => {
  const root = router.options.routes.find((r) => r.path === '/')
  const children = root?.children || []

  const visible = children.filter(
    (c) => c.meta && c.meta.title && !c.meta.hidden && userStore.hasPermission(c.meta.permission)
  )

  // 按 meta.group 归组，保持路由表声明顺序
  const groups = []
  for (const child of visible) {
    const name = child.meta.group || ''
    let bucket = groups.find((g) => g.name === name)
    if (!bucket) {
      bucket = { name, items: [] }
      groups.push(bucket)
    }
    // 子路由 path 是相对路径（'articles/list'），拼成绝对路径给 el-menu 的 index
    bucket.items.push({
      path: `/${child.path}`,
      title: child.meta.title,
      icon: ICONS[child.meta.icon] || FALLBACK_ICON
    })
  }

  return groups
})
</script>

<style scoped>
.sidebar {
  display: flex;
  flex-direction: column;
  height: 100%;
  overflow: hidden;
  /* 渐变而不是纯色：纯 #0f1523 整块看久了像没渲染完 */
  background: linear-gradient(180deg, var(--app-sidebar-bg) 0%, var(--app-sidebar-bg-2) 100%);
}

/* ---------------- 品牌区 ---------------- */
.sidebar__brand {
  display: flex;
  flex-shrink: 0;
  gap: 11px;
  align-items: center;
  height: var(--app-navbar-height);
  padding: 0 18px;
  overflow: hidden;
  border-bottom: 1px solid var(--app-sidebar-border);
}

.sidebar__logo {
  position: relative;
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  overflow: hidden;
  font-size: 17px;
  font-weight: 700;
  color: #fff;
  letter-spacing: 0.5px;
  background: linear-gradient(135deg, #3b82f6 0%, #2563eb 55%, #1d4ed8 100%);
  border-radius: 10px;
  /* 内高光 + 外投影：让方块有"实体感"，不是纯色贴片 */
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.28),
    0 4px 12px -2px rgba(37, 99, 235, 0.5);
}

/* logo 左上角的一抹高光 */
.sidebar__logo::after {
  position: absolute;
  top: -12px;
  left: -12px;
  width: 28px;
  height: 28px;
  content: '';
  background: rgba(255, 255, 255, 0.28);
  border-radius: 50%;
}

.sidebar__brand-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
  white-space: nowrap;
}

.sidebar__title {
  font-size: 15px;
  font-weight: 700;
  line-height: 1.2;
  color: #fff;
  letter-spacing: 0.6px;
}

.sidebar__subtitle {
  font-size: 11px;
  line-height: 1.2;
  color: rgba(255, 255, 255, 0.45);
  letter-spacing: 0.4px;
}

.sidebar-fade-enter-active,
.sidebar-fade-leave-active {
  transition: opacity var(--app-transition);
}

.sidebar-fade-enter-from,
.sidebar-fade-leave-to {
  opacity: 0;
}

/* ---------------- 导航区 ---------------- */
.sidebar__scroll {
  flex: 1;
  min-height: 0;
}

.sidebar__nav {
  padding: 8px 0 12px;
}

.sidebar__group + .sidebar__group {
  margin-top: 6px;
}

/* 分组标题：小字号 + 字间距，视觉上"轻到几乎只是分隔"，不抢菜单项 */
.sidebar__group-label {
  padding: 14px 22px 6px;
  font-size: 11px;
  font-weight: 600;
  color: rgba(255, 255, 255, 0.34);
  text-transform: uppercase;
  letter-spacing: 1.2px;
  white-space: nowrap;
}

:deep(.el-menu) {
  background-color: transparent;
  border-right: none;
}

/* 菜单项：胶囊 + 左右留白，hover 有底色，选中是"渐变 + 左侧亮条" */
:deep(.el-menu-item) {
  position: relative;
  height: 42px;
  padding: 0 12px !important;
  margin: 2px 10px;
  font-size: 13.5px;
  line-height: 42px;
  color: var(--app-sidebar-text);
  border-radius: var(--app-radius-sm);
  transition: background-color var(--app-transition), color var(--app-transition);
}

:deep(.el-menu-item .el-icon) {
  margin-right: 10px;
  font-size: 17px;
}

:deep(.el-menu-item:hover) {
  color: #fff;
  background-color: var(--app-sidebar-hover-bg);
}

:deep(.el-menu-item.is-active) {
  font-weight: 600;
  color: var(--app-sidebar-text-active);
  background: linear-gradient(
    90deg,
    rgba(37, 99, 235, 0.26) 0%,
    rgba(37, 99, 235, 0.08) 100%
  );
}

/* 选中项左侧的亮条：比整块高亮更克制，也更像现代后台 */
:deep(.el-menu-item.is-active)::before {
  position: absolute;
  top: 50%;
  left: -10px;
  width: 3px;
  height: 18px;
  content: '';
  background: linear-gradient(180deg, #60a5fa 0%, #2563eb 100%);
  border-radius: 0 3px 3px 0;
  transform: translateY(-50%);
}

:deep(.el-menu-item.is-active .el-icon) {
  color: #93c5fd;
}

/* ---------------- 折叠态 ---------------- */
:deep(.el-menu--collapse .el-menu-item) {
  padding: 0 !important;
  margin: 2px 10px;
  /* justify-content 必须显式写：el-menu-item 是 flex 容器，
     默认 flex-start，光靠 text-align 居中不了图标 */
  justify-content: center;
}

:deep(.el-menu--collapse .el-menu-item .el-icon) {
  width: auto;
  margin: 0;
}

:deep(.el-menu--collapse) {
  width: auto;
}

/* 禁止横向滚动：菜单项内边距 + 图标宽度会让内容比 232px 略宽，
   不禁用的话侧边栏底部会出现一条横向滚动条 */
:deep(.el-scrollbar__wrap) {
  overflow-x: hidden;
}

:deep(.el-scrollbar__bar.is-horizontal) {
  display: none;
}

/* ---------------- 底部 ---------------- */
.sidebar__footer {
  display: flex;
  flex-shrink: 0;
  gap: 8px;
  align-items: center;
  justify-content: center;
  height: 44px;
  font-size: 11px;
  color: rgba(255, 255, 255, 0.28);
  border-top: 1px solid var(--app-sidebar-border);
  white-space: nowrap;
}

.sidebar__version {
  font-weight: 600;
  letter-spacing: 0.4px;
}

.sidebar__footer-dot {
  width: 3px;
  height: 3px;
  background-color: currentColor;
  border-radius: 50%;
}

.sidebar__footer-text {
  letter-spacing: 0.4px;
}
</style>
