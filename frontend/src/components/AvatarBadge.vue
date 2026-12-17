<script setup>
import { computed } from 'vue'

const props = defineProps({
  name: { type: String, default: '' },
  color: { type: String, default: '#6366f1' },
  size: { type: Number, default: 40 }
})

const initial = computed(() => (props.name ? props.name.trim().charAt(0) : '?'))
</script>

<template>
  <span class="avatar" :style="{ background: color, width: size + 'px', height: size + 'px', fontSize: (size * 0.42) + 'px' }">
    {{ initial }}
  </span>
</template>