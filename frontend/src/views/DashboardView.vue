<script setup>
import { ref, onMounted, computed } from 'vue'
import { useRouter } from 'vue-router'
import { useAuth } from '../store/auth'
import api, { errorMessage } from '../api'
import MetricCard from '../components/MetricCard.vue'
import TrendChart from '../components/TrendChart.vue'
import DimensionBars from '../components/DimensionBars.vue'
import StatusBadge from '../components/StatusBadge.vue'
import AvatarBadge from '../components/AvatarBadge.vue'
import AppIcon from '../components/AppIcon.vue'

const auth = useAuth()
const router = useRouter()

const loading = ref(true)
const error = ref('')
const data = ref(null)
const analytics = ref(null)
const growth = ref(null)
const health = ref(null)

const isTeacher = computed(() => auth.isTeacher.value)

const engineLabel = computed(() => {
  const h = health.value
  if (!h || !h.engineMode) return '评测服务运行中'
  if (h.engineMode === 'runner') return h.runnerEnabled === false ? 'Runner 已禁用' : '真实 Runner 运行中'
  if (h.engineMode === 'mock') return 'Mock 评测引擎'
  return '评测服务运行中'
})
const evidenceClaim = computed(() => {
  const caps = health.value && Array.isArray(health.value.capabilities) ? health.value.capabilities : []
  return caps.length ? caps.join(' · ') : '多维证据'
})

async function loadHealth() {
  try {
    const res = await api.get('/health')
    health.value = res.data
  } catch (e) {
    health.value = null
  }
}

const metricCards = computed(() => {
  if (!data.value) return []
  const m = data.value.metrics
  if (isTeacher.value) {
    return [
      { icon: 'students', label: '在训学生', value: m.studentCount, accent: '#6366f1' },
      { icon: 'tasks', label: '实训任务', value: m.taskCount, accent: '#8b5cf6', to: '/tasks' },
      { icon: 'submissions', label: '累计提交', value: m.submissionCount, accent: '#06b6d4', to: '/submissions' },
      { icon: 'clock', label: '待复核', value: m.pendingReview, accent: '#f59e0b', to: '/submissions?status=SCORED' },
      { icon: 'chart', label: '平均得分', value: m.avgScore, accent: '#10b981', to: '/submissions' },
      { icon: 'target', label: '通过率', value: m.passRate + '%', accent: '#ef4444', to: '/submissions?status=REVIEWED' }
    ]
  }
  return [
    { icon: 'submissions', label: '我的提交', value: m.submissionCount, accent: '#6366f1', to: '/submissions' },
    { icon: 'clock', label: '待复核', value: m.pendingReview, accent: '#f59e0b', to: '/submissions?status=SCORED' },
    { icon: 'zap', label: '评测中', value: m.running, accent: '#06b6d4', hint: m.queued > 0 ? ('另有 ' + m.queued + ' 条排队中') : '', to: '/submissions?status=RUNNING' },
    { icon: 'chart', label: '平均得分', value: m.avgScore, accent: '#10b981', to: '/submissions' },
    { icon: 'target', label: '通过率', value: m.passRate + '%', accent: '#8b5cf6', to: '/submissions?status=REVIEWED' },
    { icon: 'star', label: '最高分', value: m.bestScore, accent: '#ef4444', to: '/submissions?sort=finalScore,desc' }
  ]
})

const heroDims = computed(() => (data.value ? data.value.dimensions.slice(0, 5) : []))
const maxDist = computed(() => {
  if (!analytics.value || !analytics.value.scoreDistribution) return 1
  return Math.max(1, ...analytics.value.scoreDistribution.map((d) => d.count))
})
const maxGrowth = computed(() => 100)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await api.get('/dashboard/summary')
    data.value = res.data
    if (isTeacher.value) {
      const a = await api.get('/analytics/overview')
      analytics.value = a.data
    } else {
      const g = await api.get('/analytics/growth')
      growth.value = g.data
    }
  } catch (e) {
    error.value = errorMessage(e, '加载总览失败')
  } finally {
    loading.value = false
  }
}

function fmt(dt) {
  if (!dt) return '-'
  return new Date(dt).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}
function goSubmissions(status) {
  router.push(status ? '/submissions?status=' + status : '/submissions')
}

onMounted(() => {
  load()
  loadHealth()
})
</script>

<template>
  <div>
    <div v-if="error" class="alert-error">{{ error }}</div>

    <div class="hero">
      <div>
        <span class="hero-badge"><AppIcon name="zap" :size="14" />{{ engineLabel }}</span>
        <h1>证据化智能评分，让实训评价看得见</h1>
        <p>采集截图、DOM、测试结果、代码与工程数据，按 rubric 生成 AI 初评，教师逐项复核写入最终成绩。</p>
        <div class="hero-cta">
          <button class="btn btn-ghost" @click="router.push('/tasks')">
            <AppIcon name="tasks" :size="16" />去提交实训
          </button>
          <button class="btn btn-ghost" @click="goSubmissions('SCORED')">
            <AppIcon name="review" :size="16" />查看待复核
          </button>
        </div>
      </div>
      <div class="hero-card">
        <div class="muted" style="color:#c7d2fe;font-size:12px;">AI 初评均分</div>
        <div class="hero-score">{{ data ? data.metrics.avgScore : '--' }}<small> / 100</small></div>
        <div class="hero-dim-row">
          <span v-for="(d, i) in heroDims" :key="i" class="hero-dim" :style="{ background: d.color }"></span>
        </div>
        <div class="muted mt-8" style="color:#c7d2fe;font-size:12px;">{{ evidenceClaim }}</div>
        <span class="float-tag t1">证据可追溯</span>

      </div>
    </div>

    <template v-if="loading">
      <div class="metric-grid">
        <div v-for="n in 6" :key="n" class="metric-card">
          <div class="skeleton" style="width:38px;height:38px;border-radius:11px;margin-bottom:12px;"></div>
          <div class="skeleton" style="width:60%;height:22px;margin-bottom:8px;"></div>
          <div class="skeleton" style="width:40%;height:12px;"></div>
        </div>
      </div>
      <div class="skeleton" style="height:240px;"></div>
    </template>

    <template v-else-if="data">
      <div v-if="health && health.engineMode === 'mock'" class="alert-error" style="background:#fff7ed;border-color:#fed7aa;color:#b45309;margin-bottom:12px;">
        当前为 Mock 模拟演示模式：以下指标与评分为演示数据，非真实检测。
      </div>
      <div v-if="health && health.engineMode === 'runner'" class="alert-error" style="background:#fff7ed;border-color:#fed7aa;color:#b45309;margin-bottom:12px;">
        Runner 在宿主机执行构建与预览，不是容器沙箱，仅适用于可信输入/本地演示。
      </div>
      <div v-if="health && health.engineMode === 'runner'" class="alert-error" style="background:#fff7ed;border-color:#fed7aa;color:#b45309;margin-bottom:12px;">
        Runner 在宿主机执行构建与预览，不是容器沙箱，仅适用于可信输入/本地演示。
      </div>
      <div class="metric-grid">
        <MetricCard v-for="(c, i) in metricCards" :key="i" v-bind="c" />
      </div>
      <div v-if="data.metrics.scoreScope" class="muted" style="font-size:12px;margin:-10px 0 16px;">{{ data.metrics.scoreScope }}</div>

      <div class="dash-grid">
        <div class="card">
          <div class="card-head">
            <span class="card-title">最近 7 天提交趋势</span>
            <span class="muted" style="font-size:12px;">共 {{ data.metrics.submissionCount }} 次提交</span>
          </div>
          <div class="card-body"><TrendChart :data="data.trend" /></div>
        </div>
        <div class="card">
          <div class="card-head"><span class="card-title">评分维度均值</span></div>
          <div class="card-body">
            <DimensionBars v-if="data.dimensions.length" :items="data.dimensions" />
            <p v-else class="muted center" style="padding: 30px 0;">暂无评分数据</p>
          </div>
        </div>
      </div>

      <!-- 教师统计洞察 -->
      <template v-if="isTeacher && analytics">
        <div class="dash-grid">
          <div class="card">
            <div class="card-head">
              <span class="card-title">分数分布</span>
              <span class="muted" style="font-size:12px;">有效提交 {{ analytics.gradedCount }} 份</span>
            </div>
            <div class="card-body">
              <div class="dist-row">
                <div v-for="d in analytics.scoreDistribution" :key="d.bucket" class="dist-col">
                  <div class="dist-bar-wrap">
                    <div class="dist-bar" :style="{ height: Math.max(4, Math.round(d.count / maxDist * 100)) + '%' }">
                      <span class="dist-val">{{ d.count }}</span>
                    </div>
                  </div>
                  <span class="dist-label">{{ d.bucket }}</span>
                </div>
              </div>
            </div>
          </div>
          <div class="card">
            <div class="card-head"><span class="card-title">通过率 / 优秀率</span></div>
            <div class="card-body">
              <div class="flex" style="gap:24px;flex-wrap:wrap;">
                <div class="rate-box">
                  <div class="rate-num" style="color:#10b981;">{{ analytics.passRate }}%</div>
                  <div class="muted" style="font-size:12px;">通过率（≥60）</div>
                </div>
                <div class="rate-box">
                  <div class="rate-num" style="color:#6366f1;">{{ analytics.excellentRate }}%</div>
                  <div class="muted" style="font-size:12px;">优秀率（≥85）</div>
                </div>
                <div class="rate-box">
                  <div class="rate-num">{{ analytics.avgScore }}</div>
                  <div class="muted" style="font-size:12px;">平均分</div>
                </div>
              </div>
              <div class="card-title mt-16" style="font-size:13px;">维度薄弱点排行</div>
              <div v-for="w in analytics.weakDimensions" :key="w.name" style="margin-top:10px;">
                <div class="dim-bar-head">
                  <span class="dim-name">{{ w.name }}</span><span class="dim-val">{{ w.avg }}%</span>
                </div>
                <div class="dim-bar-track">
                  <div class="dim-bar-fill" :style="{ width: Math.min(100, w.avg) + '%', background: '#f97316' }"></div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div class="dash-grid">
          <div class="card">
            <div class="card-head"><span class="card-title">教师复核工作量</span></div>
            <div class="card-body">
              <div v-if="analytics.teacherWorkload.length">
                <div v-for="w in analytics.teacherWorkload" :key="w.reviewerName"
                     class="flex items-center justify-between" style="padding:9px 0;border-bottom:1px dashed #eef2f8;">
                  <span style="font-weight:600;">{{ w.reviewerName }}</span>
                  <span class="muted" style="font-size:12.5px;">复核 {{ w.reviewCount }} 次 · 均分 {{ w.avgFinalScore }}</span>
                </div>
              </div>
              <p v-else class="muted center" style="padding:16px 0;">暂无复核记录</p>
            </div>
          </div>
          <div class="card">
            <div class="card-head"><span class="card-title">班级对比</span></div>
            <div class="card-body">
              <table class="data-table" style="font-size:12.5px;">
                <thead><tr><th>班级</th><th>人数</th><th>均分</th><th>通过率</th><th>优秀率</th></tr></thead>
                <tbody>
                  <tr v-for="c in analytics.classStats" :key="c.className" style="cursor:default;">
                    <td>{{ c.className }}</td><td>{{ c.count }}</td><td>{{ c.avgScore }}</td>
                    <td>{{ c.passRate }}%</td><td>{{ c.excellentRate }}%</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </div>
      </template>

      <!-- 学生成长趋势 -->
      <div v-if="!isTeacher && growth && growth.points.length" class="card mb-16">
        <div class="card-head">
          <span class="card-title">我的成长趋势</span>
          <span class="muted" style="font-size:12px;">共 {{ growth.points.length }} 次有效提交</span>
        </div>
        <div class="card-body">
          <div class="growth-row">
            <div v-for="(p, i) in growth.points" :key="i" class="growth-col">
              <div class="growth-bar-wrap">
                <div class="growth-bar" :style="{ height: Math.max(6, Math.round(p.score / 100 * 100)) + '%' }">
                  <span class="growth-val">{{ p.score }}</span>
                </div>
              </div>
              <span class="growth-label">{{ p.taskCode }}</span>
            </div>
          </div>
        </div>
      </div>

      <div class="dash-grid">
        <div class="card">
          <div class="card-head">
            <span class="card-title">进行中的任务</span>
            <router-link to="/tasks" class="btn btn-sm">全部任务</router-link>
          </div>
          <div class="card-body">
            <div v-if="data.activeTasks.length" class="flex-col gap-12">
              <div v-for="t in data.activeTasks" :key="t.id" class="pointer"
                   style="border:1px solid var(--border);border-radius:14px;padding:14px;"
                   @click="router.push('/tasks/' + t.id)">
                <div class="flex items-center justify-between gap-12 wrap">
                  <div>
                    <span class="task-code">{{ t.code }}</span>
                    <span style="font-weight:700;margin-left:8px;">{{ t.title }}</span>
                  </div>
                  <span class="chip">{{ t.difficulty }}</span>
                </div>
                <div class="flex items-center gap-12 mt-8" style="font-size:12px;color:var(--muted);">
                  <span>提交进度 {{ t.submissionCount }} 人</span>
                  <span>均分 {{ t.avgScore }}</span>
                </div>
                <div class="task-progress-track mt-8">
                  <div class="task-progress-fill" :style="{ width: t.progress + '%' }"></div>
                </div>
              </div>
            </div>
            <p v-else class="muted center" style="padding: 20px 0;">暂无进行中的任务</p>
          </div>
        </div>

        <div class="card">
          <div class="card-head">
            <span class="card-title">最近提交</span>
            <router-link to="/submissions" class="btn btn-sm">查看全部</router-link>
          </div>
          <div class="card-body" style="padding-top: 8px; padding-bottom: 8px;">
            <div v-if="data.recentSubmissions.length" class="flex-col">
              <div v-for="s in data.recentSubmissions" :key="s.id"
                   class="flex items-center gap-12 pointer"
                   style="padding:11px 0;border-bottom:1px dashed #eef2f8;"
                   @click="router.push('/submissions/' + s.id)">
                <AvatarBadge :name="s.studentName" :color="s.avatarColor" :size="34" />
                <div class="grow">
                  <div style="font-weight:600;font-size:13px;">{{ s.studentName }} · {{ s.taskCode }}</div>
                  <div class="muted" style="font-size:11.5px;">{{ fmt(s.submittedAt) }} · 证据 {{ s.evidenceCount }} 条</div>
                </div>
                <div class="text-right">
                  <div style="font-weight:800;">{{ (s.scoreAvailable || s.finalScore != null) ? (s.score != null ? s.score : '-') : '—' }}</div>
                  <StatusBadge :status="s.status" :label="s.statusLabel" />
                </div>
              </div>
            </div>
            <p v-else class="muted center" style="padding: 20px 0;">暂无提交记录</p>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.dist-row { display: flex; align-items: flex-end; gap: 14px; height: 180px; padding-top: 10px; }
.dist-col { flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: flex-end; height: 100%; gap: 8px; }
.dist-bar-wrap { flex: 1; display: flex; align-items: flex-end; width: 100%; justify-content: center; }
.dist-bar { width: 62%; max-width: 44px; background: linear-gradient(180deg, #8b5cf6, #4f46e5); border-radius: 8px 8px 4px 4px; position: relative; box-shadow: 0 6px 16px rgba(79,70,229,.25); }
.dist-val { position: absolute; top: -18px; left: 50%; transform: translateX(-50%); font-size: 11px; font-weight: 700; color: var(--brand-deep); }
.dist-label { font-size: 11px; color: var(--muted); }
.rate-box { min-width: 92px; }
.rate-num { font-size: 26px; font-weight: 800; letter-spacing: -.02em; }
.growth-row { display: flex; align-items: flex-end; gap: 14px; height: 200px; padding-top: 12px; overflow-x: auto; }
.growth-col { flex: 0 0 64px; display: flex; flex-direction: column; align-items: center; justify-content: flex-end; height: 100%; gap: 8px; }
.growth-bar-wrap { flex: 1; display: flex; align-items: flex-end; width: 100%; justify-content: center; }
.growth-bar { width: 60%; max-width: 34px; background: linear-gradient(180deg, #10b981, #06b6d4); border-radius: 8px 8px 4px 4px; position: relative; }
.growth-val { position: absolute; top: -18px; left: 50%; transform: translateX(-50%); font-size: 11px; font-weight: 700; color: #0f766e; }
.growth-label { font-size: 11px; color: var(--muted); white-space: nowrap; }
</style>