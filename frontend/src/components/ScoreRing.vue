<script setup>
import { computed } from 'vue'

const props = defineProps({
  score: { type: Number, default: 0 },
  max: { type: Number, default: 100 },
  size: { type: Number, default: 132 },
  sub: { type: String, default: 'AI 初评' }
})

const radius = computed(() => props.size / 2 - 12)
const circumference = computed(() => 2 * Math.PI * radius.value)
const pct = computed(() => Math.max(0, Math.min(1, props.max > 0 ? props.score / props.max : 0)))
const dash = computed(() => `${circumference.value * pct.value} ${circumference.value}`)
const color = computed(() => {
  const p = pct.value
  if (p >= 0.85) return '#10b981'
  if (p >= 0.7) return '#6366f1'
  if (p >= 0.6) return '#f59e0b'
  return '#ef4444'
})
</script>

<template>
  <div class="score-ring" :style="{ width: size + 'px', height: size + 'px' }">
    <svg :width="size" :height="size" :viewBox="`0 0 ${size} ${size}`">
      <circle :cx="size / 2" :cy="size / 2" :r="radius" fill="none" stroke="#eef2f8" :stroke-width="11" />
      <circle :cx="size / 2" :cy="size / 2" :r="radius" fill="none" :stroke="color" :stroke-width="11"
              stroke-linecap="round" :stroke-dasharray="dash"
              :transform="`rotate(-90 ${size / 2} ${size / 2})`" />
    </svg>
    <div class="ring-center">
      <div class="ring-num" :style="{ color }">{{ score }}</div>
      <div class="ring-sub">{{ sub }}</div>
    </div>
  </div>
</template>