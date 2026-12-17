<script setup>
defineProps({
  items: { type: Array, default: () => [] }
})
</script>

<template>
  <div class="dimension-bars">
    <div v-for="(d, i) in items" :key="i">
      <div class="dim-bar-head">
        <span class="dim-name">{{ d.name }}</span>
        <span class="dim-val">{{ d.avg }}%</span>
      </div>
      <div class="dim-bar-track">
        <div class="dim-bar-fill"
             :style="{ width: Math.min(100, d.avg) + '%', background: d.color || '#6366f1' }"></div>
      </div>
    </div>
  </div>
</template>