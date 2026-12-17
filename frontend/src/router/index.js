import { createRouter, createWebHistory } from 'vue-router'
import { useAuth } from '../store/auth'

import LoginView from '../views/LoginView.vue'
import RegisterView from '../views/RegisterView.vue'
import DashboardView from '../views/DashboardView.vue'
import SubmissionsView from '../views/SubmissionsView.vue'
import SubmissionDetailView from '../views/SubmissionDetailView.vue'
import TasksView from '../views/TasksView.vue'
import TaskDetailView from '../views/TaskDetailView.vue'
import AuditView from '../views/AuditView.vue'
import ForbiddenView from '../views/ForbiddenView.vue'
import NotFoundView from '../views/NotFoundView.vue'

const routes = [
  { path: '/login', component: LoginView, meta: { guest: true, layout: 'auth' } },
  { path: '/register', component: RegisterView, meta: { guest: true, layout: 'auth' } },
  { path: '/', component: DashboardView, meta: { requiresAuth: true, title: '总览' } },
  { path: '/submissions', component: SubmissionsView, meta: { requiresAuth: true, title: '提交记录' } },
  { path: '/submissions/:id', component: SubmissionDetailView, meta: { requiresAuth: true, title: '评测详情' } },
  { path: '/tasks', component: TasksView, meta: { requiresAuth: true, title: '实训任务' } },
  { path: '/tasks/:id', component: TaskDetailView, meta: { requiresAuth: true, title: '任务详情' } },
  { path: '/audit', component: AuditView, meta: { requiresAuth: true, title: '审计日志' } },
  { path: '/403', component: ForbiddenView, meta: { requiresAuth: true } },
  { path: '/:pathMatch(.*)*', component: NotFoundView }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior() {
    return { top: 0 }
  }
})

router.beforeEach(async (to) => {
  const auth = useAuth()
  const authed = auth.isAuthenticated.value

  if (to.meta.requiresAuth && !authed) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  if (authed && !auth.state.initialized) {
    try {
      await auth.fetchMe()
    } catch (e) {
      // token 失效时拦截器会处理
    }
    auth.state.initialized = true
  }

  if (to.meta.guest && authed) {
    return { path: '/' }
  }
  return true
})

export default router