<script setup>
import { computed } from 'vue'

const props = defineProps({
  status: { type: String, required: true },
  label: { type: String, default: '' }
})

const map = {
  QUEUED: { text: '排队中', cls: 'queued' },
  RUNNING: { text: '评测中', cls: 'running' },
  SCORED: { text: '待复核', cls: 'scored' },
  REVIEWED: { text: '已复核', cls: 'reviewed' },
  FAILED: { text: '评测失败', cls: 'failed' },
  DRAFT: { text: '草稿', cls: 'queued' },
  PUBLISHED: { text: '进行中', cls: 'reviewed' },
  CLOSED: { text: '已截止', cls: 'scored' },
  ARCHIVED: { text: '已归档', cls: 'failed' }
}

const info = computed(() => map[props.status] || { text: props.status, cls: 'queued' })
</script>

<template>
  <span class="badge" :class="'badge-' + info.cls">
    <span class="badge-dot"></span>{{ label || info.text }}
  </span>
</template>