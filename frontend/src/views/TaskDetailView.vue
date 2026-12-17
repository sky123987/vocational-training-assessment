<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '../store/auth'
import api, { errorMessage } from '../api'
import StatusBadge from '../components/StatusBadge.vue'
import AvatarBadge from '../components/AvatarBadge.vue'
import AppIcon from '../components/AppIcon.vue'
import RubricEditor from '../components/RubricEditor.vue'
import { cloneRubric, emptyRubric, rubricToJson, validateRubric } from '../utils/rubric'

const route = useRoute()
const router = useRouter()
const auth = useAuth()
const id = route.params.id
const isTeacher = computed(() => auth.isTeacher.value)

const loading = ref(true)
const error = ref('')
const detail = ref(null)
const actionMsg = ref('')

const showSubmit = ref(false)
const form = ref({ repoUrl: '', commitId: '' })
const submitting = ref(false)
const modalError = ref('')

const showEdit = ref(false)
const editForm = ref({})
const editError = ref('')
const editing = ref(false)
const deadlineInput = ref('')
const lateSaving = ref(false)
const rubricTemplates = ref({})
const editRubricOriginal = ref('')

const rubricDims = computed(() => (detail.value && detail.value.rubric ? detail.value.rubric.dimensions : []))
const editRubricErrors = computed(() => validateRubric(editForm.value.rubric || emptyRubric()))

function toLocalInput(iso) {
  if (!iso) return ''
  const d = new Date(iso)
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await api.get('/tasks/' + id)
    detail.value = res.data
    deadlineInput.value = toLocalInput(res.data.deadline)
  } catch (e) {
    error.value = errorMessage(e, '加载任务详情失败')
  } finally {
    loading.value = false
  }
}

async function loadTemplates() {
  try {
    const res = await api.get('/rubrics/templates')
    rubricTemplates.value = res.data || {}
  } catch (e) {
    rubricTemplates.value = {}
  }
}

async function changeStatus(action) {
  actionMsg.value = ''
  try {
    await api.post(`/tasks/${id}/status`, { action })

    actionMsg.value = '操作成功'
    await load()
  } catch (e) {
    actionMsg.value = errorMessage(e, '操作失败')
  }
}

async function toggleLate() {
  lateSaving.value = true
  try {
    await api.post(`/tasks/${id}/late-submission`, { allowed: !detail.value.lateSubmissionAllowed })
    await load()
  } catch (e) {
    actionMsg.value = errorMessage(e, '操作失败')
  } finally {
    lateSaving.value = false
  }
}

async function extendDeadline() {
  actionMsg.value = ''
  if (!deadlineInput.value) { actionMsg.value = '请选择新的截止时间'; return }
  try {
    await api.post(`/tasks/${id}/deadline`, { deadline: new Date(deadlineInput.value).toISOString() })
    actionMsg.value = '截止时间已更新'
    await load()
  } catch (e) {
    actionMsg.value = errorMessage(e, '操作失败')
  }
}

function openEdit() {
  editError.value = ''
  const d = detail.value
  let currentRubric = d.rubric
  if (!currentRubric && d.rubricJson) {
    try {
      currentRubric = JSON.parse(d.rubricJson)
    } catch (e) {
      currentRubric = null
    }
  }
  editForm.value = {
    title: d.title,
    description: d.description || '',
    deadline: toLocalInput(d.deadline),
    targetClasses: (d.targetClasses || []).join(','),
    maxScore: d.maxScore,
    rubric: currentRubric ? cloneRubric(currentRubric) : emptyRubric()
  }
  editRubricOriginal.value = rubricToJson(editForm.value.rubric)
  showEdit.value = true
}

async function saveEdit() {
  editError.value = ''
  if (editRubricErrors.value.length) {
    editError.value = editRubricErrors.value[0]
    return
  }
  editing.value = true
  try {
    const payload = {
      title: editForm.value.title,
      description: editForm.value.description,
      targetClasses: editForm.value.targetClasses,
      maxScore: Number(editForm.value.maxScore) || 100,
      deadline: editForm.value.deadline ? new Date(editForm.value.deadline).toISOString() : null
    }
    const nextRubricJson = rubricToJson(editForm.value.rubric)
    if (nextRubricJson !== editRubricOriginal.value) {
      payload.rubricJson = nextRubricJson
    }
    await api.put('/tasks/' + id, payload)
    showEdit.value = false
    await load()
  } catch (e) {
    editError.value = errorMessage(e, '保存失败')
  } finally {
    editing.value = false
  }
}

function openSubmit() {
  modalError.value = ''
  form.value = { repoUrl: '', commitId: '' }
  showSubmit.value = true
}

async function submitTask() {
  modalError.value = ''
  if (!form.value.repoUrl.trim()) { modalError.value = '请填写代码仓库地址'; return }
  submitting.value = true
  try {
    const res = await api.post(`/tasks/${id}/submissions`, {
      repoUrl: form.value.repoUrl.trim(),
      commitId: form.value.commitId.trim()
    })
    showSubmit.value = false
    router.push('/submissions/' + res.data.id)
  } catch (e) {
    modalError.value = errorMessage(e, '提交失败')
  } finally {
    submitting.value = false
  }
}

function fmtDate(dt) {
  if (!dt) return '未设置'
  return new Date(dt).toLocaleDateString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit' })
}
function fmt(dt) {
  if (!dt) return '-'
  return new Date(dt).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

onMounted(() => {
  load()
  loadTemplates()
})
</script>

<template>
  <div>
    <div v-if="error" class="alert-error">{{ error }}</div>

    <div v-if="loading" class="card card-body">
      <div class="skeleton" style="height:80px;margin-bottom:16px;"></div>
      <div class="skeleton" style="height:240px;"></div>
    </div>

    <template v-else-if="detail">
      <button class="btn btn-sm mb-16" @click="router.back()">
        <AppIcon name="chevron-right" :size="14" style="transform:rotate(180deg);" />返回
      </button>

      <div v-if="actionMsg" class="alert-error" style="background:rgba(99,102,241,.08);border-color:rgba(99,102,241,.25);color:var(--brand-deep);">{{ actionMsg }}</div>

      <div class="card card-body mb-16">
        <div class="flex items-center justify-between wrap gap-16">
          <div>
            <div class="flex items-center gap-12 wrap">
              <span class="task-code">{{ detail.code }}</span>
              <StatusBadge :status="detail.status" :label="detail.statusLabel" />
              <span class="chip">rubric v{{ detail.rubricVersion || 1 }}</span>
              <span v-if="detail.lateSubmissionAllowed" class="chip">允许补交</span>
            </div>
            <h1 style="font-size:22px;margin-top:10px;">{{ detail.title }}</h1>
            <div class="task-meta mt-8">
              <span class="chip">{{ detail.track }}</span>
              <span class="chip">{{ detail.difficulty }}</span>
              <span class="chip">满分 {{ detail.maxScore }}</span>
              <span class="chip">截止 {{ fmtDate(detail.deadline) }}</span>
              <span v-if="detail.ownerName" class="chip">负责教师 {{ detail.ownerName }}</span>
            </div>
            <div v-if="detail.targetClasses && detail.targetClasses.length" class="flex gap-8 wrap mt-8">
              <span v-for="c in detail.targetClasses" :key="c" class="chip">{{ c }}</span>
            </div>
          </div>
          <div class="flex gap-12">
            <button v-if="!isTeacher" class="btn btn-primary" :disabled="!detail.submitAllowed" @click="openSubmit">
              <AppIcon name="plus" :size="16" />{{ detail.submitAllowed ? '用此任务提交' : '当前不可提交' }}
            </button>
            <button v-else class="btn" @click="router.push('/submissions')">
              <AppIcon name="submissions" :size="16" />查看全部提交
            </button>
          </div>
        </div>
      </div>

      <div v-if="isTeacher" class="card card-body mb-16">
        <div class="card-title mb-16">任务操作</div>
        <div class="flex gap-12 wrap items-center">
          <button class="btn btn-sm" @click="changeStatus('PUBLISH')">发布/重开</button>
          <button class="btn btn-sm" :disabled="detail.status !== 'PUBLISHED'" @click="changeStatus('CLOSE')">截止</button>
          <button class="btn btn-sm" @click="changeStatus('ARCHIVE')">归档</button>
          <button class="btn btn-sm" @click="changeStatus('DRAFT')">转为草稿</button>
          <button class="btn btn-sm" :disabled="lateSaving" @click="toggleLate">
            {{ detail.lateSubmissionAllowed ? '关闭补交' : '开启补交' }}
          </button>
          <button class="btn btn-sm" @click="openEdit">编辑任务</button>
        </div>
        <div class="flex gap-8 wrap items-center mt-16">
          <span class="muted" style="font-size:12.5px;">延长/修改截止：</span>
          <input v-model="deadlineInput" type="datetime-local" class="input" style="width:230px;padding:8px 12px;" />
          <button class="btn btn-sm" @click="extendDeadline">保存截止时间</button>
        </div>
      </div>

      <div class="dash-grid">
        <div class="detail-main">
          <div class="card card-body">
            <div class="card-title mb-16">任务说明</div>
            <p style="color:var(--ink-soft);line-height:1.8;">{{ detail.description || '暂无说明' }}</p>
          </div>

          <div class="card">
            <div class="card-head">
              <span class="card-title">评分标准 · {{ detail.rubric ? detail.rubric.title : 'Rubric' }}</span>
              <span class="muted" style="font-size:12px;">细则总分 {{ detail.maxScore }}</span>
            </div>
            <div class="card-body">
              <div v-for="d in rubricDims" :key="d.code" style="margin-bottom:20px;">
                <div class="flex items-center justify-between" style="margin-bottom:8px;">
                  <span style="font-weight:700;">
                    <span class="dim-color-dot" :style="{ background: d.color }"></span>{{ d.name }}
                  </span>
                  <span class="muted">权重 {{ d.weight }}%</span>
                </div>
                <div v-for="it in d.items" :key="it.code" class="info-row">
                  <span class="ir-label">{{ it.name }}</span>
                  <span class="ir-value">{{ it.max }} 分 · {{ it.metric }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div class="detail-side">
          <div class="card card-body">
            <div class="card-title mb-16">任务概况</div>
            <div class="info-row"><span class="ir-label">有效提交</span><span class="ir-value">{{ detail.submissionCount }} 人</span></div>
            <div class="info-row"><span class="ir-label">当前均分</span><span class="ir-value">{{ detail.avgScore }}</span></div>
            <div class="info-row"><span class="ir-label">截止日期</span><span class="ir-value">{{ fmtDate(detail.deadline) }}</span></div>
            <div class="info-row"><span class="ir-label">rubric 版本</span><span class="ir-value">v{{ detail.rubricVersion || 1 }}</span></div>
          </div>

          <div class="card">
            <div class="card-head"><span class="card-title">{{ isTeacher ? '最近提交' : '我的提交' }}</span></div>
            <div class="card-body" style="padding-top:8px;padding-bottom:8px;">
              <div v-if="detail.recentSubmissions.length">
                <div v-for="s in detail.recentSubmissions" :key="s.id"
                     class="flex items-center gap-12 pointer"
                     style="padding:10px 0;border-bottom:1px dashed #eef2f8;"
                     @click="router.push('/submissions/' + s.id)">
                  <AvatarBadge :name="s.studentName" :color="s.avatarColor" :size="32" />
                  <div class="grow">
                    <div style="font-weight:600;font-size:13px;">{{ s.studentName }}</div>
                    <div class="muted" style="font-size:11.5px;">{{ fmt(s.submittedAt) }}</div>
                  </div>
                  <div class="text-right">
                    <div style="font-weight:800;">{{ s.finalScore != null ? s.finalScore : (s.scoreAvailable && s.totalScore != null ? s.totalScore : '—') }}</div>
                    <StatusBadge :status="s.status" :label="s.statusLabel" />
                  </div>
                </div>
              </div>
              <p v-else class="muted center" style="padding:16px 0;">暂无提交</p>
            </div>
          </div>
        </div>
      </div>

      <div v-if="showSubmit" class="modal-overlay" @click.self="showSubmit = false">
        <div class="modal">
          <div class="modal-head">
            <span class="card-title">提交到「{{ detail.code }} {{ detail.title }}」</span>
            <button class="icon-btn" @click="showSubmit = false"><AppIcon name="close" :size="18" /></button>
          </div>
          <div class="modal-body">
            <div v-if="modalError" class="alert-error">{{ modalError }}</div>
            <div class="field">
              <label class="label">代码仓库地址</label>
              <input v-model="form.repoUrl" class="input" placeholder="https://codearts.example.com/.../repo" />
            </div>
            <div class="field">
              <label class="label">Commit ID</label>
              <input v-model="form.commitId" class="input" placeholder="如 a1b2c3d（选填）" />
            </div>
          </div>
          <div class="modal-foot">
            <button class="btn" @click="showSubmit = false">取消</button>
            <button class="btn btn-primary" :disabled="submitting" @click="submitTask">
              <span v-if="submitting" class="spinner"></span>{{ submitting ? '提交中...' : '提交评测' }}
            </button>
          </div>
        </div>
      </div>

      <div v-if="showEdit" class="modal-overlay" @click.self="showEdit = false">
        <div class="modal" style="max-width:920px;width:min(920px,calc(100vw - 32px));">
          <div class="modal-head">
            <span class="card-title">编辑任务</span>
            <button class="icon-btn" @click="showEdit = false"><AppIcon name="close" :size="18" /></button>
          </div>
          <div class="modal-body">
            <div v-if="editError" class="alert-error">{{ editError }}</div>
            <div class="field">
              <label class="label">标题</label>
              <input v-model="editForm.title" class="input" />
            </div>
            <div class="field">
              <label class="label">说明</label>
              <textarea v-model="editForm.description" class="input"></textarea>
            </div>
            <div class="flex gap-12">
              <div class="field grow">
                <label class="label">满分</label>
                <input v-model="editForm.maxScore" type="number" class="input" />
              </div>
              <div class="field grow">
                <label class="label">截止时间</label>
                <input v-model="editForm.deadline" type="datetime-local" class="input" />
              </div>
            </div>
            <div class="field">
              <label class="label">目标班级（逗号分隔）</label>
              <input v-model="editForm.targetClasses" class="input" />
            </div>
            <div class="field">
              <label class="label">评分标准（修改后保存会自动递增版本号）</label>
              <RubricEditor v-model="editForm.rubric" :templates="rubricTemplates" />
            </div>
          </div>
          <div class="modal-foot">
            <button class="btn" @click="showEdit = false">取消</button>
            <button class="btn btn-primary" :disabled="editing || editRubricErrors.length > 0" @click="saveEdit">
              <span v-if="editing" class="spinner"></span>保存
            </button>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.dim-color-dot {
  display: inline-block;
  width: 9px;
  height: 9px;
  border-radius: 3px;
  margin-right: 8px;
}
</style>