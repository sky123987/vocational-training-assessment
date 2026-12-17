<script setup>
import { computed } from 'vue'
import { useAuth } from '../store/auth'
import AppIcon from './AppIcon.vue'
import AvatarBadge from './AvatarBadge.vue'

const auth = useAuth()

const items = computed(() => auth.isTeacher.value
  ? [
      { to: '/', icon: 'dashboard', label: '总览' },
      { to: '/submissions', icon: 'submissions', label: '全部提交' },
      { to: '/tasks', icon: 'tasks', label: '任务管理' },
      { to: '/audit', icon: 'shield', label: '审计日志' }
    ]
  : [
      { to: '/', icon: 'dashboard', label: '总览' },
      { to: '/submissions', icon: 'submissions', label: '我的提交' },
      { to: '/tasks', icon: 'tasks', label: '我的任务' }
    ])

const user = computed(() => auth.state.user || {})
const roleLabel = computed(() => (user.value.role === 'TEACHER' ? '教师' : user.value.role === 'ADMIN' ? '管理员' : '学生'))
</script>

<template>
  <aside class="app-sidebar">
    <div class="sidebar-brand">
      <div class="brand-logo">
        <AppIcon name="shield" :size="22" />
      </div>
      <div>
        <div class="brand-name">SkillProof</div>
        <div class="brand-sub">实训智评 · 证据化评分</div>
      </div>
    </div>

    <nav class="sidebar-nav">
      <router-link v-for="item in items" :key="item.to" :to="item.to" class="nav-item"
                   :class="{ active: $route.path === item.to || ($route.path.startsWith(item.to) && item.to !== '/') }">
        <AppIcon :name="item.icon" :size="19" />
        <span>{{ item.label }}</span>
      </router-link>
    </nav>

    <div class="sidebar-footer">
      <div class="sidebar-user">
        <AvatarBadge :name="user.name" :color="user.avatarColor" :size="38" />
        <div>
          <div class="u-name">{{ user.name }}</div>
          <div class="u-role">{{ roleLabel }}{{ user.studentNo ? ' · ' + user.studentNo : '' }}</div>
        </div>
      </div>
    </div>
  </aside>
</template>