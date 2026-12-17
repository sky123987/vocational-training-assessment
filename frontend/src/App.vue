<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useAuth } from './store/auth'
import AppSidebar from './components/AppSidebar.vue'
import AppTopbar from './components/AppTopbar.vue'
import AppIcon from './components/AppIcon.vue'

const route = useRoute()
const auth = useAuth()

const showShell = computed(() => !!route.meta.requiresAuth && auth.isAuthenticated.value)

const mobileItems = [
  { to: '/', icon: 'dashboard', label: '总览' },
  { to: '/submissions', icon: 'submissions', label: '提交' },
  { to: '/tasks', icon: 'tasks', label: '任务' }
]
</script>

<template>
  <div v-if="showShell" class="app-shell">
    <AppSidebar />
    <div class="app-main">
      <AppTopbar />
      <main class="app-content">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </main>
      <nav class="mobile-nav">
        <router-link v-for="item in mobileItems" :key="item.to" :to="item.to" class="mobile-nav-item">
          <AppIcon :name="item.icon" :size="22" />
          <span>{{ item.label }}</span>
        </router-link>
      </nav>
    </div>
  </div>
  <router-view v-else />
</template>