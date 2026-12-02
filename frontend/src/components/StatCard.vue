<!--
  统计卡片（成员D前端）
  统一的「图标 + 标签 + 数值 + 辅助说明」卡片，用于日志/审计/报表/导出页顶部。
  只负责展示，不携带业务逻辑。
-->
<template>
  <div class="stat-card" :class="`stat-card--${tone}`">
    <div class="stat-card__icon">
      <el-icon :size="22"><component :is="icon" /></el-icon>
    </div>
    <div class="stat-card__body">
      <p class="stat-card__label">{{ label }}</p>
      <p class="stat-card__value">
        {{ displayValue }}<span v-if="suffix" class="stat-card__suffix">{{ suffix }}</span>
      </p>
      <p v-if="hint" class="stat-card__hint">{{ hint }}</p>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

defineOptions({ name: 'StatCard' })

const props = defineProps({
  label: { type: String, required: true },
  value: { type: [String, Number], default: 0 },
  hint: { type: String, default: '' },
  suffix: { type: String, default: '' },
  /** 主色：primary / success / warning / danger / info / violet */
  tone: { type: String, default: 'primary' },
  /** Element Plus 图标组件 */
  icon: { type: [Object, Function], default: null }
})

const displayValue = computed(() => {
  if (props.value === null || props.value === undefined || props.value === '') return '—'
  return typeof props.value === 'number' ? props.value.toLocaleString('zh-CN') : props.value
})
</script>

<style scoped>
.stat-card {
  position: relative;
  display: flex;
  gap: 14px;
  align-items: flex-start;
  padding: 18px;
  overflow: hidden;
  background: var(--app-bg-card);
  border: 1px solid var(--app-border);
  border-radius: var(--app-radius);
  box-shadow: var(--app-shadow-card);
  transition: transform var(--app-transition), box-shadow var(--app-transition);
}

.stat-card:hover {
  box-shadow: var(--app-shadow-pop);
  transform: translateY(-2px);
}

.stat-card::after {
  position: absolute;
  top: -36px;
  right: -36px;
  width: 110px;
  height: 110px;
  content: '';
  background: currentColor;
  border-radius: 50%;
  opacity: 0.06;
}

.stat-card__icon {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  color: #fff;
  border-radius: 12px;
  box-shadow: 0 6px 14px rgba(16, 24, 40, 0.12);
}

.stat-card__body {
  min-width: 0;
}

.stat-card__label {
  margin: 0;
  font-size: 13px;
  color: var(--app-text-3);
}

.stat-card__value {
  margin: 4px 0 0;
  font-size: 26px;
  font-weight: 700;
  line-height: 32px;
  color: var(--app-text-1);
}

.stat-card__suffix {
  margin-left: 3px;
  font-size: 13px;
  font-weight: 500;
  color: var(--app-text-3);
}

.stat-card__hint {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 18px;
  color: var(--app-text-3);
}

/* 色系 */
.stat-card--primary {
  color: var(--app-primary);
}
.stat-card--primary .stat-card__icon {
  background: linear-gradient(135deg, #2f6fed, #6d9af2);
}

.stat-card--success {
  color: var(--app-success);
}
.stat-card--success .stat-card__icon {
  background: linear-gradient(135deg, #2e9e5b, #6dbb8c);
}

.stat-card--warning {
  color: var(--app-warning);
}
.stat-card--warning .stat-card__icon {
  background: linear-gradient(135deg, #d98b16, #e4ae5c);
}

.stat-card--danger {
  color: var(--app-danger);
}
.stat-card--danger .stat-card__icon {
  background: linear-gradient(135deg, #d64545, #e27d7d);
}

.stat-card--info {
  color: var(--app-info);
}
.stat-card--info .stat-card__icon {
  background: linear-gradient(135deg, #7a8699, #a2aab8);
}

.stat-card--violet {
  color: #7c5cff;
}
.stat-card--violet .stat-card__icon {
  background: linear-gradient(135deg, #7c5cff, #a78bfa);
}
</style>
