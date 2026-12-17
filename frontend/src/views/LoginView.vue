<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuth } from '../store/auth'
import api, { errorMessage } from '../api'
import AppIcon from '../components/AppIcon.vue'

const router = useRouter()
const route = useRoute()
const auth = useAuth()

const form = ref({ username: '', password: '' })
const loading = ref(false)
const error = ref('')

const health = ref(null)
const engineLabel = computed(() => {
  const h = health.value
  if (!h || !h.engineMode) return '评测服务运行中'
  if (h.engineMode === 'runner') return h.runnerEnabled === false ? 'Runner 已禁用' : '真实 Runner 运行中'
  if (h.engineMode === 'mock') return 'Mock 评测引擎'
  return '评测服务运行中'
})

async function loadHealth() {
  try {
    const res = await api.get('/health')
    health.value = res.data
  } catch (e) {
    health.value = null
  }
}
onMounted(loadHealth)

function fill(username, password) {
  form.value = { username, password }
}

async function submit() {
  error.value = ''
  if (!form.value.username || !form.value.password) {
    error.value = '请输入用户名和密码'
    return
  }
  loading.value = true
  try {
    await auth.login(form.value.username, form.value.password)
    auth.state.initialized = true
    const redirect = route.query.redirect
    router.push(typeof redirect === 'string' && redirect ? redirect : '/')
  } catch (e) {
    error.value = errorMessage(e, '登录失败，请检查账号密码')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-bg" aria-hidden="true">
      <span class="orb orb-a"></span>
      <span class="orb orb-b"></span>
      <span class="orb orb-c"></span>
      <div class="auth-grid"></div>
    </div>

    <div class="auth-shell">
      <section class="auth-side">
        <div class="auth-brand">
          <span class="brand-logo"><AppIcon name="shield" :size="22" /></span>
          <div>
            <div class="brand-name">SkillProof</div>
            <div class="brand-sub">实训智评 · 证据化智能评分</div>
          </div>
        </div>

        <span class="hero-badge"><AppIcon name="zap" :size="14" />{{ engineLabel }}</span>
        <div v-if="health && health.engineMode === 'mock'" style="margin-top:8px;font-size:12px;color:#fde68a;">当前为 Mock 模拟演示模式：所有评分为演示数据，非真实检测。</div>
        <h1>让每一次实训<br /><span class="grad-text">都有据可查</span></h1>
        <p>采集页面截图、DOM、测试结果、代码与工程数据，按 rubric 生成 AI 初评；教师逐项复核后写入最终成绩。</p>

        <div class="auth-features">
          <div class="auth-feature">
            <span class="af-icon"><AppIcon name="layers" :size="17" /></span>过程性评价 · 看结果也看过程
          </div>
          <div class="auth-feature">
            <span class="af-icon"><AppIcon name="target" :size="17" /></span>证据可回溯 · 每个扣分项绑定证据
          </div>
          <div class="auth-feature">
            <span class="af-icon"><AppIcon name="review" :size="17" /></span>教师终审 · AI 初评 + 人工复核
          </div>
        </div>

        <div class="auth-foot">HUAWEI ICT COMPETITION · 创新赛赛道一</div>
      </section>

      <section class="auth-main">
        <div class="auth-card">
          <div class="auth-card-head">
            <h2>登录 SkillProof</h2>
            <p class="auth-sub">欢迎回来，请输入账号密码进入工作台</p>
          </div>

          <div v-if="error" class="alert-error">{{ error }}</div>

          <form @submit.prevent="submit">
            <div class="field">
              <label class="label">用户名 / 学号</label>
              <input v-model="form.username" class="input" placeholder="请输入用户名或学号" autocomplete="username" />
            </div>
            <div class="field">
              <label class="label">密码</label>
              <input v-model="form.password" type="password" class="input" placeholder="请输入密码" autocomplete="current-password" />
            </div>
            <button type="submit" class="btn btn-primary btn-block" :disabled="loading">
              <span v-if="loading" class="spinner"></span>
              {{ loading ? '登录中...' : '登 录' }}
            </button>
          </form>

          <div class="demo-accounts">
            演示账号（点击填充）：<br />
            教师 <b @click="fill('zhoumin', 'Teacher@123')">zhoumin / Teacher@123</b><br />
            学生 <b @click="fill('20230101', 'Student@123')">20230101 / Student@123</b>
          </div>

          <div class="auth-switch">
            还没有学生账号？<router-link to="/register">立即注册</router-link>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>