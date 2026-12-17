<script setup>
import { useRouter } from 'vue-router'
import AppIcon from './AppIcon.vue'

const props = defineProps({
  icon: { type: String, default: 'chart' },
  label: { type: String, default: '' },
  value: { type: [String, Number], default: '0' },
  hint: { type: String, default: '' },
  accent: { type: String, default: '#6366f1' },
  to: { type: String, default: '' }
})

const router = useRouter()

function onSpace(e) {
  if (!props.to) return
  e.preventDefault()
  router.push(props.to)
}
</script>

<template>
  <router-link v-if="to" :to="to" class="metric-card metric-card-link" @keydown.space="onSpace">
    <div class="metric-icon" :style="{ background: accent + '1a', color: accent }">
      <AppIcon :name="icon" :size="20" />
    </div>
    <div class="metric-value">{{ value }}</div>
    <div class="metric-label">{{ label }}</div>
    <div v-if="hint" class="metric-hint">{{ hint }}</div>
  </router-link>
  <div v-else class="metric-card">
    <div class="metric-icon" :style="{ background: accent + '1a', color: accent }">
      <AppIcon :name="icon" :size="20" />
    </div>
    <div class="metric-value">{{ value }}</div>
    <div class="metric-label">{{ label }}</div>
    <div v-if="hint" class="metric-hint">{{ hint }}</div>
  </div>
</template>

<style scoped>
.metric-card-link {
  text-decoration: none;
  color: inherit;
  cursor: pointer;
}
.metric-card-link:focus-visible {
  outline: 2px solid var(--brand, #4f46e5);
  outline-offset: 2px;
}
</style>