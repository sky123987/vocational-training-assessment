<script setup>
import AppIcon from '../components/AppIcon.vue'
</script>

<template>
  <div class="card" style="max-width: 540px; margin: 60px auto; padding: 48px 34px; text-align: center;">
    <div class="empty-icon">
      <AppIcon name="search" :size="30" />
    </div>
    <h2 style="font-size: 22px;">404 · 页面不存在</h2>
    <p class="muted" style="margin: 10px 0 22px;">你访问的页面不存在或已被移动。</p>
    <router-link to="/" class="btn btn-primary">返回工作台</router-link>
  </div>
</template>