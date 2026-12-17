<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useAuth } from '../store/auth'
import api, { errorMessage } from '../api'
import StatusBadge from '../components/StatusBadge.vue'
import EmptyState from '../components/EmptyState.vue'
import AppIcon from '../components/AppIcon.vue'
import RubricEditor from '../components/RubricEditor.vue'
import { emptyRubric, rubricToJson, validateRubric } from '../utils/rubric'

const auth = useAuth()
const router = useRouter()
const isTeacher = computed(() => auth.isTeacher.value)

const loading = ref(true)
const error = ref('')
const tasks = ref([])
const rubricTemplates = ref({})

const showModal = ref(false)
const saving = ref(false)
const modalError = ref('')
const form = ref({
  code: '', title: '', description: '', track: 'Web 前端',
  difficulty: '中', deadline: '', maxScore: 100,
  targetClasses: '', lateSubmissionAllowed: false,
  rubric: emptyRubric()
})
const rubricErrors = computed(() => validateRubric(form.value.rubric))

async function loadTemplates() {
  try {
    const res = await api.get('/rubrics/templates')
    rubricTemplates.value = res.data || {}
  } catch (e) {
    rubricTemplates.value = {}
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await api.get('/tasks')
    tasks.value = res.data
  } catch (e) {
    error.value = errorMessage(e, '加载任务失败')
  } finally {
    loading.value = false
  }
}

function openModal() {
  modalError.value = ''
  form.value = {
    code: '', title: '', description: '', track: 'Web 前端',
    difficulty: '中', deadline: '', maxScore: 100,
    targetClasses: '', lateSubmissionAllowed: false,
    rubric: emptyRubric()
  }
  showModal.value = true
}

async function createTask(publishNow) {
  modalError.value = ''
  if (!form.value.code.trim()) { modalError.value = '请填写任务编号'; return }
  if (!form.value.title.trim()) { modalError.value = '请填写任务标题'; return }
  if (rubricErrors.value.length) { modalError.value = rubricErrors.value[0]; return }
  saving.value = true
  try {
    const payload = {
      code: form.value.code.trim(),
      title: form.value.title.trim(),
      description: form.value.description,
      track: form.value.track,
      difficulty: form.value.difficulty,
      maxScore: Number(form.value.maxScore) || 100,
      rubricJson: rubricToJson(form.value.rubric),
      targetClasses: form.value.targetClasses,
      lateSubmissionAllowed: form.value.lateSubmissionAllowed,
      publishNow,
      deadline: form.value.deadline ? new Date(form.value.deadline).toISOString() : null
    }
    await api.post('/tasks', payload)
    showModal.value = false
    await load()
  } catch (e) {
    modalError.value = errorMessage(e, '创建任务失败')
  } finally {
    saving.value = false
  }
}

function fmtDate(dt) {
  if (!dt) return '未设置'
  return new Date(dt).toLocaleDateString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit' })
}

onMounted(() => {
  load()
  loadTemplates()
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <div class="page-title">{{ isTeacher ? '任务管理' : '实训任务' }}</div>
        <div class="page-sub">共 {{ tasks.length }} 个实训任务</div>
      </div>
      <button v-if="isTeacher" class="btn btn-primary" @click="openModal">
        <AppIcon name="plus" :size="16" />新建任务
      </button>
    </div>

    <div v-if="error" class="alert-error">{{ error }}</div>

    <div v-if="loading" class="task-grid">
      <div v-for="n in 3" :key="n" class="skeleton" style="height:240px;border-radius:18px;"></div>
    </div>

    <div v-else-if="tasks.length" class="task-grid">
      <div v-for="t in tasks" :key="t.id" class="task-card" @click="router.push('/tasks/' + t.id)">
        <div class="flex items-center justify-between">
          <span class="task-code">{{ t.code }}</span>
          <StatusBadge :status="t.status" :label="t.statusLabel" />
        </div>
        <h3>{{ t.title }}</h3>
        <div class="task-meta">
          <span class="chip">{{ t.track }}</span>
          <span class="chip">{{ t.difficulty }}</span>
          <span class="chip">满分 {{ t.maxScore }}</span>
          <span class="chip">rubric v{{ t.rubricVersion || 1 }}</span>
        </div>
        <div style="font-size:12.5px;color:var(--muted);">
          负责教师 {{ t.ownerName || '未指定' }} · 截止 {{ fmtDate(t.deadline) }}
        </div>
        <div v-if="t.targetClasses && t.targetClasses.length" class="flex gap-8 wrap">
          <span v-for="c in t.targetClasses" :key="c" class="chip">{{ c }}</span>
        </div>
        <div class="flex items-center justify-between" style="font-size:12px;color:var(--muted);">
          <span>有效提交 / 均分</span><span>{{ t.submissionCount }} 人 / {{ t.avgScore }}</span>
        </div>
        <div class="task-progress-track">
          <div class="task-progress-fill" :style="{ width: t.progress + '%' }"></div>
        </div>
        <div v-if="t.lateSubmissionAllowed" class="muted" style="font-size:11.5px;">已开启补交</div>
      </div>
    </div>

    <div v-else class="card">
      <EmptyState icon="tasks" title="暂无实训任务"
                  :desc="isTeacher ? '还没有创建任务，点击右上角新建任务。' : '暂时没有可用的实训任务。'"
                  :action-text="isTeacher ? '新建任务' : ''" @action="openModal" />
    </div>

    <div v-if="showModal" class="modal-overlay" @click.self="showModal = false">
      <div class="modal" style="max-width:920px;width:min(920px,calc(100vw - 32px));">
        <div class="modal-head">
          <span class="card-title">新建实训任务</span>
          <button class="icon-btn" @click="showModal = false"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body">
          <div v-if="modalError" class="alert-error">{{ modalError }}</div>
          <div class="field">
            <label class="label">任务编号</label>
            <input v-model="form.code" class="input" placeholder="如 WEB-102" />
          </div>
          <div class="field">
            <label class="label">任务标题</label>
            <input v-model="form.title" class="input" placeholder="任务名称" />
          </div>
          <div class="field">
            <label class="label">任务说明</label>
            <textarea v-model="form.description" class="input" placeholder="任务要求与说明"></textarea>
          </div>
          <div class="flex gap-12">
            <div class="field grow">
              <label class="label">方向</label>
              <input v-model="form.track" class="input" />
            </div>
            <div class="field grow">
              <label class="label">难度</label>
              <select v-model="form.difficulty" class="input">
                <option>易</option><option>中</option><option>难</option>
              </select>
            </div>
          </div>
          <div class="flex gap-12">
            <div class="field grow">
              <label class="label">满分</label>
              <input v-model="form.maxScore" type="number" class="input" />
            </div>
            <div class="field grow">
              <label class="label">截止日期</label>
              <input v-model="form.deadline" type="datetime-local" class="input" />
            </div>
          </div>
          <div class="field">
            <label class="label">目标班级（逗号分隔，留空为全部）</label>
            <input v-model="form.targetClasses" class="input" placeholder="如 软件2301,软件2302" />
          </div>
          <div class="field">
            <label class="label">评分标准（rubric）</label>
            <RubricEditor v-model="form.rubric" :templates="rubricTemplates" />
          </div>
          <label class="flex items-center gap-8" style="font-size:13px;color:var(--ink-soft);">
            <input v-model="form.lateSubmissionAllowed" type="checkbox" /> 允许截止后补交
          </label>
        </div>
        <div class="modal-foot">
          <button class="btn" @click="createTask(false)" :disabled="saving || rubricErrors.length > 0">保存草稿</button>
          <button class="btn btn-primary" @click="createTask(true)" :disabled="saving || rubricErrors.length > 0">
            <span v-if="saving" class="spinner"></span>创建并发布
          </button>
        </div>
      </div>
    </div>
  </div>
</template>