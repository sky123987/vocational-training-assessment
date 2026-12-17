<script setup>
import AppIcon from './AppIcon.vue'

defineProps({
  icon: { type: String, default: 'search' },
  title: { type: String, default: '暂无数据' },
  desc: { type: String, default: '' },
  actionText: { type: String, default: '' }
})
defineEmits(['action'])
</script>

<template>
  <div class="empty-state">
    <div class="empty-icon">
      <AppIcon :name="icon" :size="30" />
    </div>
    <h3>{{ title }}</h3>
    <p v-if="desc">{{ desc }}</p>
    <button v-if="actionText" class="btn btn-primary" @click="$emit('action')">{{ actionText }}</button>
  </div>
</template>