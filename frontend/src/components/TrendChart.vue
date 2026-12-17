<script setup>
import { computed } from 'vue'

const props = defineProps({
  data: { type: Array, default: () => [] }
})

const maxVal = computed(() => Math.max(1, ...props.data.map((d) => d.count || 0)))
function heightPct(count) {
  return Math.max(6, Math.round(((count || 0) / maxVal.value) * 100))
}
</script>

<template>
  <div class="trend-chart">
    <div v-for="(d, idx) in data" :key="idx" class="trend-col">
      <div class="trend-bar" :style="{ height: heightPct(d.count) + '%' }">
        <span v-if="d.count > 0" class="trend-val">{{ d.count }}</span>
      </div>
      <span class="trend-date">{{ d.date }}</span>
    </div>
  </div>
</template>