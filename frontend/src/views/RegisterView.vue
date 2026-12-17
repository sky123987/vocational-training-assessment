<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuth } from '../store/auth'
import { errorMessage } from '../api'
import AppIcon from '../components/AppIcon.vue'

const router = useRouter()
const auth = useAuth()

const form = ref({ username: '', password: '', confirm: '', name: '', studentNo: '', className: '' })
const loading = ref(false)
const error = ref('')

function validate() {
  const f = form.value
  if (!f.username || !f.password || !f.name || !f.studentNo) return '请完整填写用户名、密码、姓名与学号'
  if (f.username.length < 3) return '用户名至少 3 位'
  if (f.password.length < 8) return '密码至少 8 位'
  if (!/[A-Za-z]/.test(f.password) || !/[0-9]/.test(f.password)) return '密码必须同时包含字母和数字'
  if (f.password !== f.confirm) return '两次输入的密码不一致'
  if (!/^[A-Za-z0-9]{4,20}$/.test(f.studentNo)) return '学号需为 4-20 位字母或数字'
  return ''
}

async function submit() {
  error.value = ''
  const msg = validate()
  if (msg) {
    error.value = msg
    return
  }
  loading.value = true
  try {
    await auth.register({
      username: form.value.username.trim(),
      password: form.value.password,
      name: form.value.name.trim(),
      studentNo: form.value.studentNo.trim(),
      className: form.value.className.trim()
    })
    auth.state.initialized = true
    router.push('/')
  } catch (e) {
    error.value = errorMessage(e, '注册失败，请稍后再试')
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

        <span class="hero-badge"><AppIcon name="star" :size="14" />学生自助注册</span>
        <h1>开启你的<br /><span class="grad-text">实训评价之旅</span></h1>
        <p>注册学生账号后即可领取实训任务、提交代码仓库，并查看逐项证据与 AI 初评结果。</p>

        <div class="auth-features">
          <div class="auth-feature">
            <span class="af-icon"><AppIcon name="code" :size="17" /></span>绑定 Git 仓库与 commit
          </div>
          <div class="auth-feature">
            <span class="af-icon"><AppIcon name="chart" :size="17" /></span>查看维度得分与证据链
          </div>
          <div class="auth-feature">
            <span class="af-icon"><AppIcon name="shield" :size="17" /></span>教师账号由管理员开通，安全可控
          </div>
        </div>

        <div class="auth-foot">HUAWEI ICT COMPETITION · 创新赛赛道一</div>
      </section>

      <section class="auth-main">
        <div class="auth-card">
          <div class="auth-card-head">
            <h2>注册学生账号</h2>
            <p class="auth-sub">教师账号由管理员开通，不开放自助注册</p>
          </div>

          <div v-if="error" class="alert-error">{{ error }}</div>

          <form @submit.prevent="submit">
            <div class="field">
              <label class="label">用户名</label>
              <input v-model="form.username" class="input" placeholder="3-32 位，将作为登录账号" />
            </div>
            <div class="field">
              <label class="label">密码</label>
              <input v-model="form.password" type="password" class="input" placeholder="至少 8 位，含字母和数字" />
            </div>
            <div class="field">
              <label class="label">确认密码</label>
              <input v-model="form.confirm" type="password" class="input" placeholder="请再次输入密码" />
            </div>
            <div class="field">
              <label class="label">姓名</label>
              <input v-model="form.name" class="input" placeholder="真实姓名" />
            </div>
            <div class="field">
              <label class="label">学号</label>
              <input v-model="form.studentNo" class="input" placeholder="4-20 位字母或数字" />
            </div>
            <div class="field">
              <label class="label">班级（选填）</label>
              <input v-model="form.className" class="input" placeholder="如 软件技术 2301" />
            </div>
            <button type="submit" class="btn btn-primary btn-block" :disabled="loading">
              <span v-if="loading" class="spinner"></span>
              {{ loading ? '注册中...' : '注册并登录' }}
            </button>
          </form>

          <div class="auth-switch">
            已有账号？<router-link to="/login">返回登录</router-link>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>