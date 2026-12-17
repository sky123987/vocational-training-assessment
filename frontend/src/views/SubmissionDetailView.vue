<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '../store/auth'
import api, { errorMessage } from '../api'
import StatusBadge from '../components/StatusBadge.vue'
import AvatarBadge from '../components/AvatarBadge.vue'
import ScoreRing from '../components/ScoreRing.vue'
import AppIcon from '../components/AppIcon.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuth()
const id = route.params.id

const loading = ref(true)
const error = ref('')
const detail = ref(null)
const artifacts = ref([])
const artifactsError = ref('')
const previewUrls = []

const reviewItems = ref([])
const reviewComment = ref('')
const reviewing = ref(false)
const reviewError = ref('')
const reviewDone = ref(false)

const aiLoading = ref(false)
const aiError = ref('')
const aiNotice = ref('')

let timer = null

const isTeacher = computed(() => auth.isTeacher.value)
const status = computed(() => (detail.value ? detail.value.status : ''))
// 分数展示口径：
// 1) finalScore 非空 -> 教师终评（真实 0 分也算有效分数）；
// 2) 否则 scoreAvailable 为真且 totalScore 非空 -> AI 初评；
// 3) 其余（无自动评分/未知）-> 不渲染 ScoreRing，展示「—/待人工评分」，不得把未知回退成 0。
const hasDisplayScore = computed(() => {
  if (!detail.value) return false
  if (detail.value.finalScore != null) return true
  return !!(detail.value.scoreAvailable && detail.value.totalScore != null)
})
const displayScore = computed(() => {
  if (!detail.value) return null
  if (detail.value.finalScore != null) return detail.value.finalScore
  if (detail.value.scoreAvailable && detail.value.totalScore != null) return detail.value.totalScore
  return null
})
const canReview = computed(() => !!(detail.value && detail.value.canReview))
const aiReview = computed(() => (detail.value ? detail.value.aiReview : null))
const aiContent = computed(() => (aiReview.value ? aiReview.value.content : null))
const isMockSubmission = computed(() => !!(detail.value
  && (detail.value.mockData || (detail.value.scoreItems || []).some((it) => it.source === 'MOCK'))))
const scoreDiff = computed(() => {
  if (!detail.value || !detail.value.scoreAvailable
      || detail.value.finalScore == null || detail.value.totalScore == null) return null
  return Math.round((detail.value.finalScore - detail.value.totalScore) * 10) / 10
})

async function load(silent = false) {
  if (!silent) loading.value = true
  error.value = ''
  try {
    const res = await api.get('/submissions/' + id)
    detail.value = res.data
    if (res.data.canReview) {
      reviewItems.value = (res.data.scoreItems || []).map((it) => ({
        id: it.id,
        dimensionName: it.dimensionName,
        itemName: it.itemName,
        score: it.score,
        maxScore: it.maxScore,
        comment: it.comment || '',
        reason: '',
        evaluationStatus: it.evaluationStatus || 'AUTO_EVALUATED'
      }))
    }
    if (res.data.status === 'QUEUED' || res.data.status === 'RUNNING') {
      startPoll()
    } else {
      stopPoll()
      if (!silent || artifacts.value.length === 0) loadArtifacts()
    }
  } catch (e) {
    if (e.response && e.response.status === 403) {
      router.replace('/403')
    } else if (!silent) {
      error.value = errorMessage(e, '加载提交详情失败')
    }
  } finally {
    loading.value = false
  }
}

function startPoll() {
  if (timer) return
  timer = setInterval(() => load(true), 1600)
}
function stopPoll() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

async function submitReview() {
  reviewError.value = ''
  reviewing.value = true
  try {
    const adjustments = reviewItems.value.map((it) => ({
      itemId: it.id,
      score: it.score === '' || it.score == null ? null : Number(it.score),
      comment: it.comment,
      reason: it.reason
    }))
    const res = await api.post(`/submissions/${id}/review`, {
      adjustments,
      comment: reviewComment.value
    })
    detail.value = res.data
    reviewDone.value = true
    stopPoll()
  } catch (e) {
    reviewError.value = errorMessage(e, '复核提交失败')
  } finally {
    reviewing.value = false
  }
}

async function generateAiReview() {
  aiError.value = ''
  aiNotice.value = ''
  aiLoading.value = true
  try {
    const res = await api.post(`/submissions/${id}/ai-review`)
    detail.value = { ...detail.value, aiReview: res.data }
    aiNotice.value = res.data && res.data.source === 'TEMPLATE'
      ? '已生成模板复盘（未启用真实模型或已回退）'
      : '已生成 AI 复盘草稿'
  } catch (e) {
    aiError.value = errorMessage(e, '生成 AI 复盘失败')
  } finally {
    aiLoading.value = false
  }
}

async function approveAiReview() {
  aiError.value = ''
  aiNotice.value = ''
  aiLoading.value = true
  try {
    const res = await api.post(`/submissions/${id}/ai-review/approve`)
    detail.value = { ...detail.value, aiReview: res.data }
    aiNotice.value = '已审批通过，学生可见'
  } catch (e) {
    aiError.value = errorMessage(e, '审批 AI 复盘失败')
  } finally {
    aiLoading.value = false
  }
}

function fmt(dt) {
  if (!dt) return '-'
  return new Date(dt).toLocaleString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}
function fmtShort(dt) {
  if (!dt) return '-'
  return new Date(dt).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}
const durationText = computed(() => {
  if (!detail.value || detail.value.durationMs == null) return '-'
  return (detail.value.durationMs / 1000).toFixed(1) + ' s'
})
function diffClass(v) {
  if (v == null || v === 0) return 'diff-zero'
  return v > 0 ? 'diff-up' : 'diff-down'
}
function diffText(v) {
  if (v == null) return '—'
  if (v === 0) return '±0'
  return (v > 0 ? '+' : '') + v
}

function apiPath(url) {
  if (!url) return ''
  return url.startsWith('/api/') ? url.slice(4) : url
}

function revokePreviewUrls() {
  previewUrls.forEach((u) => URL.revokeObjectURL(u))
  previewUrls.length = 0
}

async function loadArtifacts() {
  artifactsError.value = ''
  revokePreviewUrls()
  artifacts.value = []
  try {
    const res = await api.get(`/submissions/${id}/artifacts`)
    artifacts.value = res.data || []
    await Promise.all(artifacts.value.map(async (a) => {
      if (a.type === 'screenshot' && a.url) {
        try {
          const response = await api.get(apiPath(a.url), { responseType: 'blob' })
          a.objectUrl = URL.createObjectURL(response.data)
          previewUrls.push(a.objectUrl)
        } catch (e) {
          a.objectUrl = ''
        }
      }
    }))
  } catch (e) {
    artifactsError.value = errorMessage(e, '加载证据文件失败')
  }
}

async function downloadArtifact(a) {
  try {
    const response = await api.get(apiPath(a.url), { responseType: 'blob' })
    const url = URL.createObjectURL(response.data)
    const link = document.createElement('a')
    link.href = url
    link.download = a.fileName || 'evidence'
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (e) {
    artifactsError.value = errorMessage(e, '下载证据失败')
  }
}

onMounted(() => load())
onUnmounted(() => {
  stopPoll()
  revokePreviewUrls()
})
</script>

<template>
  <div>
    <div v-if="error" class="alert-error">{{ error }}</div>

    <div v-if="loading" class="card card-body">
      <div class="skeleton" style="height:60px;margin-bottom:16px;"></div>
      <div class="skeleton" style="height:200px;"></div>
    </div>

    <template v-else-if="detail">
      <button class="btn btn-sm mb-16" @click="router.back()">
        <AppIcon name="chevron-right" :size="14" style="transform:rotate(180deg);" />返回
      </button>

      <div class="card card-body mb-16">
        <div class="flex items-center justify-between wrap gap-16">
          <div class="flex items-center gap-16">
            <AvatarBadge :name="detail.studentName" :color="detail.avatarColor" :size="52" />
            <div>
              <div class="flex items-center gap-12 wrap">
                <span style="font-size:18px;font-weight:800;">{{ detail.studentName }}</span>
                <StatusBadge :status="detail.status" :label="detail.statusLabel" />
                <span class="tag" v-if="detail.submittedLate">补交</span>
                <span class="tag tag-dim" v-if="detail.superseded">已被最新取代</span>
              </div>
              <div class="muted mt-8" style="font-size:13px;">
                {{ detail.studentNo }} · {{ detail.className }} · {{ detail.taskTitle }}（{{ detail.taskCode }}）
              </div>
              <div class="muted" style="font-size:12px;">
                提交时间：{{ fmt(detail.submittedAt) }} · rubric v{{ detail.rubricVersion || 1 }}
              </div>
            </div>
          </div>
          <a v-if="detail.repoUrl" :href="detail.repoUrl" target="_blank" rel="noopener" class="btn btn-sm">
            <AppIcon name="code" :size="15" />查看仓库
          </a>
        </div>
      </div>

      <div class="detail-grid">
        <div class="detail-main">
          <div class="card card-body">
            <div v-if="isMockSubmission" class="alert-error" style="background:#fff7ed;border-color:#fed7aa;color:#b45309;margin-bottom:12px;">
              本提交包含 Mock 模拟演示数据：以下分数为演示数据，非真实检测。
            </div>
            <div class="score-ring-wrap">
              <ScoreRing v-if="hasDisplayScore" :score="displayScore" :max="100" :size="140"
                         :sub="detail.finalScore != null ? '教师终评' : (detail.scoreAvailable ? 'AI 初评' : '待人工评分')" />
              <div v-else class="score-ring-empty">
                <div class="ring-num">—</div>
                <div class="ring-sub">待人工评分</div>
              </div>
              <div class="grow">
                <div class="flex" style="gap:28px;flex-wrap:wrap;">
                  <div>
                    <div class="muted" style="font-size:12px;">AI 初评</div>
                    <div style="font-size:22px;font-weight:800;">{{ detail.scoreAvailable ? (detail.aiTotalScore != null ? detail.aiTotalScore : '-') : '—' }}</div>
                  </div>
                  <div>
                    <div class="muted" style="font-size:12px;">教师终评</div>
                    <div style="font-size:22px;font-weight:800;color:var(--brand-deep);">{{ detail.finalScore != null ? detail.finalScore : '待复核' }}</div>
                  </div>
                  <div>
                    <div class="muted" style="font-size:12px;">分差</div>
                    <div class="diff-badge" :class="diffClass(scoreDiff)">{{ scoreDiff == null ? '—' : diffText(scoreDiff) }}</div>
                  </div>
                  <div>
                    <div class="muted" style="font-size:12px;">评分细项</div>
                    <div style="font-size:22px;font-weight:800;">{{ detail.evidenceCount }}</div>
                  </div>
                  <div>
                    <div class="muted" style="font-size:12px;">证据文件</div>
                    <div style="font-size:22px;font-weight:800;">{{ detail.artifactCount != null ? detail.artifactCount : artifacts.length }}</div>
                  </div>
                </div>
                <div v-if="!detail.scoreAvailable && detail.finalScore == null && (status === 'SCORED' || status === 'REVIEWED')"
                     class="summary-text mt-16" style="color:#b45309;">
                  暂无自动评分：{{ detail.autoScoredCount || 0 }} 项自动评分，{{ detail.manualRequiredCount || 0 }} 项待人工评分，请教师复核逐项打分。
                </div>
                <div v-if="detail.summaryText" class="summary-text mt-16">{{ detail.summaryText }}</div>
              </div>
            </div>
          </div>

          <div v-if="artifacts.length || artifactsError" class="card">
            <div class="card-head">
              <span class="card-title">证据文件</span>
              <span class="muted" style="font-size:12px;">{{ detail.artifactCount != null ? detail.artifactCount : artifacts.length }} 个</span>
            </div>
            <div class="card-body">
              <div v-if="artifactsError" class="alert-error">{{ artifactsError }}</div>
              <div class="artifact-grid">
                <div v-for="a in artifacts" :key="a.id" class="artifact-card">
                  <img v-if="a.type === 'screenshot' && a.objectUrl" :src="a.objectUrl" :alt="a.fileName" />
                  <div class="artifact-name">{{ a.fileName }}</div>
                  <div class="muted" style="font-size:11px;">{{ a.type }} · {{ Math.round((a.sizeBytes || 0) / 1024) }} KB</div>
                  <button type="button" class="btn btn-sm" @click="downloadArtifact(a)">下载</button>
                </div>
              </div>
            </div>
          </div>

          <div v-if="detail.dimensions.length" class="card">
            <div class="card-head"><span class="card-title">维度得分（AI → 教师）</span></div>
            <div class="card-body">
              <div v-for="d in detail.dimensions" :key="d.code" style="margin-bottom:16px;">
                <div class="dim-bar-head">
                  <span class="dim-name">{{ d.name }}</span>
                  <span class="dim-val">{{ d.aiScore }} → {{ d.score }} / {{ d.max }}</span>
                </div>
                <div class="dim-bar-track">
                  <div class="dim-bar-fill" :style="{ width: Math.min(100, d.percent) + '%', background: d.color }"></div>
                </div>
              </div>
            </div>
          </div>

          <div class="card">
            <div class="card-head">
              <span class="card-title">逐项证据与 AI/教师 diff</span>
              <span class="muted" style="font-size:12px;">共 {{ detail.scoreItems.length }} 项</span>
            </div>
            <div class="card-body">
              <div v-for="it in detail.scoreItems" :key="it.id" class="evidence-card">
                <div class="evidence-head">
                  <div class="flex items-center gap-8 wrap">
                    <span class="evidence-dim">{{ it.dimensionName }}</span>
                    <span class="evidence-item-name">{{ it.itemName }}</span>
                  </div>
                  <div class="evidence-score">
                    <span v-if="it.source === 'MOCK'" class="eval-badge manual" style="margin-right:6px;">模拟演示数据</span>
                    <template v-if="it.evaluationStatus === 'MANUAL_REQUIRED'">
                      <span class="eval-badge manual">待人工评分</span>
                      <span class="muted" style="font-size:12px;margin-left:6px;">/ {{ it.maxScore }}</span>
                    </template>
                    <template v-else>
                      <span class="muted" style="font-size:12px;">{{ it.aiScore }}</span>
                      <AppIcon name="arrow-right" :size="12" style="margin:0 4px;color:var(--muted-2);" />
                      {{ it.score }}<span> / {{ it.maxScore }}</span>
                      <span class="diff-badge sm" :class="diffClass(it.scoreDiff)">{{ diffText(it.scoreDiff) }}</span>
                    </template>
                  </div>
                </div>
                <div class="evidence-text">{{ it.evidence }}</div>
                <div class="evidence-comment">
                  <b>AI 评语：</b>{{ it.aiComment || it.comment }}
                  <div v-if="it.comment && it.aiComment && it.comment !== it.aiComment" style="margin-top:4px;">
                    <b>教师评语：</b>{{ it.comment }}
                  </div>
                </div>
                <div class="evidence-meta">
                  <span v-if="it.source === 'MOCK'">数据来源：MOCK 模拟演示</span>
                  <span v-else>来源：{{ it.source || 'AI' }}</span>
                  <span v-if="it.evaluationStatus === 'MANUAL_REQUIRED'" class="eval-inline">状态：待人工评分</span>
                  <span v-else>状态：自动评估</span>
                  <span v-if="it.confidence != null">置信度：{{ it.confidence }}</span>
                  <span v-if="it.evaluationReason" class="eval-reason">原因：{{ it.evaluationReason }}</span>
                  <span v-if="it.weight">维度权重：{{ it.weight }}%</span>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div class="detail-side">
          <div class="card">
            <div class="card-head">
              <span class="card-title">AI 复盘</span>
              <span v-if="aiReview" class="eval-badge" :class="aiReview.source === 'MODEL' ? 'auto' : 'manual'">
                {{ aiReview.source === 'MODEL' ? '真实模型' : '模板回退' }}
              </span>
              <span v-if="aiReview && aiReview.expired" class="eval-badge manual">已过期</span>
            </div>
            <div class="card-body">
              <div v-if="aiError" class="alert-error">{{ aiError }}</div>
              <div v-if="aiNotice" class="ai-notice">{{ aiNotice }}</div>
              <div v-if="aiReview && aiReview.expired" class="ai-fallback">该复盘生成后评分已变更，已过期：学生不可见，教师需重新生成并重新审批。</div>
              <p v-if="aiReview && aiReview.expired && !isTeacher" class="muted" style="font-size:13px;">该 AI 复盘已过期，暂不可查看。</p>
              <div v-if="aiReview && (!aiReview.expired || isTeacher)" class="ai-review">
                <div class="ai-meta muted" style="font-size:11.5px;">
                  模型：{{ aiReview.model || '-' }} · 版本：{{ aiReview.promptVersion || '-' }}
                  · 状态：{{ aiReview.expired ? '已过期' : (aiReview.status === 'APPROVED' ? '已审批' : '草稿') }}
                  <span v-if="aiReview.status === 'APPROVED' && aiReview.approvedBy"> · 审批人：{{ aiReview.approvedBy }}</span>
                </div>
                <div v-if="aiReview.fallbackReason" class="ai-fallback">说明：{{ aiReview.fallbackReason }}</div>
                <div class="ai-summary">{{ aiContent && aiContent.summary }}</div>
                <div v-if="aiContent && aiContent.strengths && aiContent.strengths.length" class="ai-block">
                  <div class="ai-block-title">做得好的地方</div>
                  <ul>
                    <li v-for="(p, i) in aiContent.strengths" :key="i">{{ p.text }}<span class="ai-ref">（引用：{{ p.ref }}）</span></li>
                  </ul>
                </div>
                <div v-if="aiContent && aiContent.weaknesses && aiContent.weaknesses.length" class="ai-block">
                  <div class="ai-block-title">主要失分原因</div>
                  <ul>
                    <li v-for="(p, i) in aiContent.weaknesses" :key="i">{{ p.text }}<span class="ai-ref">（引用：{{ p.ref }}）</span></li>
                  </ul>
                </div>
                <div v-if="aiContent && aiContent.nextSteps && aiContent.nextSteps.length" class="ai-block">
                  <div class="ai-block-title">下一步改进建议</div>
                  <ul>
                    <li v-for="(s, i) in aiContent.nextSteps" :key="i">{{ s }}</li>
                  </ul>
                </div>
                <div v-if="aiContent && aiContent.confidence != null" class="muted" style="font-size:11.5px;">置信度：{{ aiContent.confidence }}</div>
              </div>
              <p v-else-if="!aiReview" class="muted" style="font-size:13px;">暂无 AI 复盘{{ isTeacher ? '，可点击下方按钮生成' : '' }}。</p>
              <div v-if="isTeacher" class="flex gap-8 mt-8">
                <button class="btn btn-sm" :disabled="aiLoading || !(status === 'SCORED' || status === 'REVIEWED')" @click="generateAiReview">
                  <span v-if="aiLoading" class="spinner"></span>{{ aiReview ? '重新生成' : '生成 AI 复盘' }}
                </button>
                <button v-if="aiReview && aiReview.status !== 'APPROVED'" class="btn btn-sm btn-primary"
                        :disabled="aiLoading || aiReview.expired" @click="approveAiReview">审核通过</button>
              </div>
              <p v-if="isTeacher && !(status === 'SCORED' || status === 'REVIEWED')" class="muted" style="font-size:12px;margin-top:6px;">提交尚未完成评测，暂不能生成 AI 复盘。</p>
            </div>
          </div>

          <div class="card card-body">
            <div class="card-title mb-16">AI 评语</div>
            <div class="summary-text">{{ detail.summaryText || '暂无评语' }}</div>
          </div>

          <div class="card card-body">
            <div class="card-title mb-16">提交信息</div>
            <div class="info-row"><span class="ir-label">任务编号</span><span class="ir-value">{{ detail.taskCode }}</span></div>
            <div class="info-row"><span class="ir-label">rubric 版本</span><span class="ir-value">v{{ detail.rubricVersion || 1 }}</span></div>
            <div class="info-row"><span class="ir-label">Commit</span><span class="ir-value">{{ detail.commitId || '-' }}</span></div>
            <div class="info-row"><span class="ir-label">评测耗时</span><span class="ir-value">{{ durationText }}</span></div>
            <div class="info-row"><span class="ir-label">复核教师</span><span class="ir-value">{{ detail.reviewerName || '—' }}</span></div>
          </div>

          <div v-if="detail.reviewHistory && detail.reviewHistory.length" class="card">
            <div class="card-head"><span class="card-title">复核历史</span></div>
            <div class="card-body">
              <div v-for="h in detail.reviewHistory" :key="h.id" style="padding:8px 0;border-bottom:1px dashed #eef2f8;">
                <div class="flex items-center justify-between">
                  <span style="font-weight:600;">{{ h.reviewerName }}</span>
                  <span style="font-weight:800;color:var(--brand-deep);">{{ h.finalScore }}</span>
                </div>
                <div class="muted" style="font-size:11.5px;">{{ fmtShort(h.createdAt) }}</div>
                <div v-if="h.comment" style="font-size:12.5px;color:var(--ink-soft);margin-top:4px;">{{ h.comment }}</div>
              </div>
            </div>
          </div>

          <div v-if="detail.scoreRevisions && detail.scoreRevisions.length" class="card">
            <div class="card-head"><span class="card-title">评分修订日志</span></div>
            <div class="card-body">
              <div v-for="r in detail.scoreRevisions" :key="r.id" style="padding:8px 0;border-bottom:1px dashed #eef2f8;">
                <div class="flex items-center justify-between">
                  <span style="font-weight:600;font-size:13px;">{{ r.itemName }}</span>
                  <span class="muted" style="font-size:12.5px;">{{ r.oldScore }} → {{ r.newScore }}</span>
                </div>
                <div class="muted" style="font-size:11.5px;">{{ r.reviewerName }} · {{ fmtShort(r.createdAt) }}</div>
                <div v-if="r.reason" style="font-size:12.5px;color:var(--ink-soft);margin-top:2px;">{{ r.reason }}</div>
              </div>
            </div>
          </div>

          <div class="card card-body">
            <div class="card-title mb-16">评测时间线</div>
            <div class="timeline">
              <div class="timeline-item">
                <div class="tl-title">提交创建</div>
                <div class="tl-time">{{ fmt(detail.submittedAt) }}</div>
              </div>
              <div v-if="detail.evaluatedAt" class="timeline-item">
                <div class="tl-title">{{ detail.scoreAvailable ? 'AI 初评完成' : (detail.finalScore != null ? '评测完成' : '评测完成（待人工评分）') }}</div>
                <div class="tl-time">{{ fmt(detail.evaluatedAt) }}</div>
              </div>
              <div v-if="detail.reviewedAt" class="timeline-item">
                <div class="tl-title">教师复核完成</div>
                <div class="tl-time">{{ fmt(detail.reviewedAt) }}</div>
              </div>
            </div>
          </div>

          <div v-if="canReview" class="card">
            <div class="card-head">
              <span class="card-title">教师复核</span>
              <span class="badge badge-scored"><span class="badge-dot"></span>待复核</span>
            </div>
            <div class="card-body">
              <div v-if="reviewError" class="alert-error">{{ reviewError }}</div>
              <div v-if="reviewDone" class="alert-error" style="background:#dcfce7;border-color:#bbf7d0;color:#15803d;">
                复核已提交成功！
              </div>
              <div style="max-height:360px;overflow-y:auto;padding-right:4px;">
                <div v-for="it in reviewItems" :key="it.id" style="margin-bottom:14px;">
                  <div class="flex items-center justify-between gap-8">
                    <span style="font-size:12.5px;font-weight:600;">
                      {{ it.itemName }}
                      <span v-if="it.evaluationStatus === 'MANUAL_REQUIRED'" class="eval-badge manual sm">待人工评分</span>
                    </span>
                    <div class="flex items-center gap-8">
                      <input v-model="it.score" type="number" step="0.5" min="0" :max="it.maxScore" class="score-input" />
                      <span class="muted" style="font-size:12px;">/ {{ it.maxScore }}</span>
                    </div>
                  </div>
                  <input v-model="it.reason" class="input" style="margin-top:6px;padding:6px 10px;font-size:12px;"
                         placeholder="改分原因（可选）" />
                </div>
              </div>
              <div class="field mt-8">
                <label class="label">复核意见</label>
                <textarea v-model="reviewComment" class="input" placeholder="填写整体复核意见"></textarea>
              </div>
              <button class="btn btn-primary btn-block" :disabled="reviewing" @click="submitReview">
                <span v-if="reviewing" class="spinner"></span>{{ reviewing ? '提交中...' : '提交复核' }}
              </button>
            </div>
          </div>

          <div v-else-if="detail.status === 'SCORED'" class="card card-body">
            <div class="card-title mb-16">复核权限</div>
            <p class="muted" style="font-size:13px;">当前任务不在你的任课/班级范围内，或你没有复核权限。</p>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.tag {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 7px;
  font-size: 10.5px;
  font-weight: 700;
  background: rgba(245, 158, 11, 0.16);
  color: #b45309;
}
.tag-dim { background: rgba(148, 163, 184, 0.18); color: #64748b; }
.diff-badge {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 8px;
  font-size: 12px;
  font-weight: 800;
  margin-left: 6px;
}
.diff-badge.sm { font-size: 11px; margin-left: 8px; }
.diff-up { background: rgba(16, 185, 129, 0.15); color: #047857; }
.diff-down { background: rgba(239, 68, 68, 0.13); color: #b91c1c; }
.diff-zero { background: rgba(148, 163, 184, 0.16); color: #64748b; }
.eval-badge {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 8px;
  font-size: 11px;
  font-weight: 700;
}
.eval-badge.sm { font-size: 10px; margin-left: 6px; }
.eval-badge.manual { background: rgba(245, 158, 11, 0.16); color: #b45309; }
.eval-badge.auto { background: rgba(16, 185, 129, 0.14); color: #047857; }
.eval-inline { color: #b45309; font-weight: 600; }
.eval-reason { color: #b45309; }
.ai-notice { background: rgba(16, 185, 129, 0.1); color: #047857; border-radius: 8px; padding: 6px 10px; font-size: 12px; margin-bottom: 8px; }
.ai-review { display: flex; flex-direction: column; gap: 8px; }
.ai-meta { margin-bottom: 2px; }
.ai-fallback { font-size: 11.5px; color: #b45309; background: rgba(245, 158, 11, 0.1); padding: 5px 9px; border-radius: 8px; }
.ai-summary { font-size: 13px; color: var(--ink-soft); line-height: 1.6; }
.ai-block-title { font-size: 12.5px; font-weight: 700; color: var(--brand-deep); margin-bottom: 2px; }
.ai-block ul { margin: 0; padding-left: 18px; }
.ai-block li { font-size: 12.5px; color: var(--ink-soft); line-height: 1.6; }
.ai-ref { color: var(--muted-2); font-size: 11px; }
.artifact-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 12px;
}
.artifact-card {
  border: 1px solid #e8ecf5;
  border-radius: 12px;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  background: #fafbff;
}
.artifact-card img {
  width: 100%;
  height: 110px;
  object-fit: cover;
  border-radius: 8px;
  background: #eef2ff;
}
.artifact-name {
  font-size: 12px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.score-ring-empty {
  width: 140px;
  height: 140px;
  border-radius: 50%;
  border: 11px solid #eef2f8;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.score-ring-empty .ring-num {
  font-size: 34px;
  font-weight: 800;
  color: #94a3b8;
}
.score-ring-empty .ring-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--muted);
}
</style>