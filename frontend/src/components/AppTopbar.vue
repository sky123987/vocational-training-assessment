<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '../store/auth'
import AvatarBadge from './AvatarBadge.vue'
import AppIcon from './AppIcon.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuth()

const title = computed(() => route.meta.title || '工作台')
const user = computed(() => auth.state.user || {})
const roleLabel = computed(() => (user.value.role === 'TEACHER' ? '教师' : user.value.role === 'ADMIN' ? '管理员' : '学生'))

async function handleLogout() {
  await auth.logout()
  router.push('/login')
}
</script>

<template>
  <header class="app-topbar">
    <div class="topbar-title">{{ title }}</div>
    <div class="topbar-right">
      <span class="role-pill">
        <AppIcon name="user" :size="14" />{{ roleLabel }}
      </span>
      <div class="user-badge">
        <AvatarBadge :name="user.name" :color="user.avatarColor" :size="34" />
        <div>
          <div class="ub-name">{{ user.name }}</div>
          <div class="ub-sub">{{ user.username }}</div>
        </div>
      </div>
      <button class="btn btn-sm" @click="handleLogout">
        <AppIcon name="logout" :size="15" />退出
      </button>
    </div>
  </header>
</template>