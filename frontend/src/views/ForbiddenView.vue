<script setup>
import AppIcon from '../components/AppIcon.vue'
</script>

<template>
  <div class="card" style="max-width: 540px; margin: 60px auto; padding: 48px 34px; text-align: center;">
    <div class="empty-icon" style="background: #fee2e2; color: #ef4444;">
      <AppIcon name="alert" :size="30" />
    </div>
    <h2 style="font-size: 22px;">403 · 无权访问</h2>
    <p class="muted" style="margin: 10px 0 22px;">你没有权限查看该页面或该学生的数据，如果是误操作请联系管理员。</p>
    <router-link to="/" class="btn btn-primary">返回工作台</router-link>
  </div>
</template>