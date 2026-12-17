<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuth } from '../store/auth'
import api, { errorMessage } from '../api'
import StatusBadge from '../components/StatusBadge.vue'
import AvatarBadge from '../components/AvatarBadge.vue'
import EmptyState from '../components/EmptyState.vue'
import AppIcon from '../components/AppIcon.vue'

const auth = useAuth()
const router = useRouter()
const route = useRoute()
const isTeacher = computed(() => auth.isTeacher.value)

const loading = ref(true)
const error = ref('')
const content = ref([])
const totalElements = ref(0)
const totalPages = ref(0)
const page = ref(0)
const size = 10

const VALID_STATUS = ['', 'QUEUED', 'RUNNING', 'SCORED', 'REVIEWED', 'FAILED']
const VALID_SORT = ['submittedAt,desc', 'submittedAt,asc', 'finalScore,desc', 'finalScore,asc']
const DEFAULT_SORT = 'submittedAt,desc'

function normalizeStatus(value) {
  return typeof value === 'string' && VALID_STATUS.includes(value) ? value : ''
}
function normalizeSort(value) {
  return typeof value === 'string' && VALID_SORT.includes(value) ? value : DEFAULT_SORT
}

const statusKey = ref(normalizeStatus(route.query.status))
const keyword = ref('')
const taskId = ref('')
const className = ref('')
const sort = ref(normalizeSort(route.query.sort))

const tasks = ref([])
const classes = ref([])

const filters = [
  { key: '', label: '全部' },
  { key: 'QUEUED', label: '排队中' },
  { key: 'RUNNING', label: '评测中' },
  { key: 'SCORED', label: '待复核' },
  { key: 'REVIEWED', label: '已复核' },
  { key: 'FAILED', label: '评测失败' }
]

const sortOptions = [
  { v: 'submittedAt,desc', t: '最新提交' },
  { v: 'submittedAt,asc', t: '最早提交' },
  { v: 'finalScore,desc', t: '得分从高到低' },
  { v: 'finalScore,asc', t: '得分从低到高' }
]

async function fetchList() {
  loading.value = true
  error.value = ''
  try {
    const params = { page: page.value, size, sort: sort.value }
    if (statusKey.value) params.status = statusKey.value
    if (keyword.value.trim()) params.keyword = keyword.value.trim()
    if (taskId.value) params.taskId = taskId.value
    if (className.value) params.className = className.value
    const res = await api.get('/submissions', { params })
    content.value = res.data.content || []
    totalElements.value = res.data.totalElements || 0
    totalPages.value = res.data.totalPages || 0
  } catch (e) {
    error.value = errorMessage(e, '加载提交记录失败')
  } finally {
    loading.value = false
  }
}

async function loadMeta() {
  try {
    const res = await api.get('/tasks')
    tasks.value = res.data
  } catch (e) { /* ignore */ }
  if (isTeacher.value) {
    try {
      const res = await api.get('/students')
      classes.value = [...new Set(res.data.map((s) => s.className).filter(Boolean))]
    } catch (e) { /* ignore */ }
  }
}

function syncQuery() {
  const query = { ...route.query }
  if (statusKey.value) query.status = statusKey.value
  else delete query.status
  if (sort.value !== DEFAULT_SORT) query.sort = sort.value
  else delete query.sort
  const same = String(route.query.status || '') === String(query.status || '')
    && String(route.query.sort || '') === String(query.sort || '')
  if (!same) router.replace({ query })
}

function applyFilter() {
  page.value = 0
  syncQuery()
  fetchList()
}

function changePage(delta) {
  const next = page.value + delta
  if (next < 0 || next >= totalPages.value) return
  page.value = next
  fetchList()
}

const showModal = ref(false)
const form = ref({ taskId: '', repoUrl: '', commitId: '' })
const submitting = ref(false)
const modalError = ref('')

function openModal() {
  modalError.value = ''
  form.value = { taskId: '', repoUrl: '', commitId: '' }
  showModal.value = true
}

async function submitNew() {
  modalError.value = ''
  if (!form.value.taskId) { modalError.value = '请选择实训任务'; return }
  if (!form.value.repoUrl.trim()) { modalError.value = '请填写代码仓库地址'; return }
  submitting.value = true
  try {
    const res = await api.post(`/tasks/${form.value.taskId}/submissions`, {
      repoUrl: form.value.repoUrl.trim(),
      commitId: form.value.commitId.trim()
    })
    showModal.value = false
    router.push('/submissions/' + res.data.id)
  } catch (e) {
    modalError.value = errorMessage(e, '创建提交失败')
  } finally {
    submitting.value = false
  }
}

async function exportCsv() {
  try {
    const params = {}
    if (taskId.value) params.taskId = taskId.value
    if (className.value) params.className = className.value
    if (statusKey.value) params.status = statusKey.value
    const res = await api.get('/export/submissions', { params, responseType: 'blob' })
    const url = window.URL.createObjectURL(new Blob([res.data]))
    const a = document.createElement('a')
    a.href = url
    a.download = 'skillproof_submissions.csv'
    a.click()
    window.URL.revokeObjectURL(url)
  } catch (e) {
    error.value = errorMessage(e, '导出失败')
  }
}

const expandedHistory = ref({})

function toggleHistory(id) {
  expandedHistory.value = { ...expandedHistory.value, [id]: !expandedHistory.value[id] }
}
function isHistoryOpen(id) {
  return !!expandedHistory.value[id]
}

function fmt(dt) {
  if (!dt) return '-'
  return new Date(dt).toLocaleString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

watch(
  () => [route.query.status, route.query.sort],
  () => {
    const nextStatus = normalizeStatus(route.query.status)
    const nextSort = normalizeSort(route.query.sort)
    if (nextStatus === statusKey.value && nextSort === sort.value) return
    statusKey.value = nextStatus
    sort.value = nextSort
    page.value = 0
    fetchList()
  }
)

onMounted(() => {
  loadMeta()
  fetchList()
})
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <div class="page-title">{{ isTeacher ? '全部提交' : '我的提交' }}</div>
        <div class="page-sub">共 {{ totalElements }} 条 · 第 {{ page + 1 }} / {{ Math.max(totalPages, 1) }} 页 · 每页 {{ size }} 条</div>
      </div>
      <div class="flex gap-12">
        <button v-if="isTeacher" class="btn" @click="exportCsv">
          <AppIcon name="chart" :size="16" />导出 CSV
        </button>
        <button v-if="!isTeacher" class="btn btn-primary" @click="openModal">
          <AppIcon name="plus" :size="16" />新建模拟提交
        </button>
      </div>
    </div>

    <div v-if="error" class="alert-error">{{ error }}</div>

    <div class="card">
      <div class="card-body">
        <div class="toolbar">
          <div class="filter-group">
            <button v-for="f in filters" :key="f.key" class="filter-chip"
                    :class="{ active: statusKey === f.key }"
                    @click="statusKey = f.key; applyFilter()">{{ f.label }}</button>
          </div>
          <div class="flex gap-8 wrap items-center">
            <select v-model="taskId" class="input" style="width:190px;padding:9px 12px;" @change="applyFilter">
              <option value="">全部任务</option>
              <option v-for="t in tasks" :key="t.id" :value="t.id">{{ t.code }} · {{ t.title }}</option>
            </select>
            <select v-if="isTeacher" v-model="className" class="input" style="width:150px;padding:9px 12px;" @change="applyFilter">
              <option value="">全部班级</option>
              <option v-for="c in classes" :key="c" :value="c">{{ c }}</option>
            </select>
            <select v-model="sort" class="input" style="width:150px;padding:9px 12px;" @change="applyFilter">
              <option v-for="s in sortOptions" :key="s.v" :value="s.v">{{ s.t }}</option>
            </select>
            <div class="search-box">
              <span class="search-icon"><AppIcon name="search" :size="16" /></span>
              <input v-model="keyword" class="input" style="width:220px;"
                     placeholder="学生/学号/任务，回车搜索" @keyup.enter="applyFilter" />
            </div>
            <button class="btn btn-sm" @click="applyFilter">搜索</button>
          </div>
        </div>

        <div v-if="loading">
          <div v-for="n in 6" :key="n" class="skeleton skeleton-row"></div>
        </div>

        <template v-else-if="content.length">
          <div class="table-scroll">
            <table class="data-table">
              <thead>
                <tr>
                  <th>学生</th>
                  <th>任务</th>
                  <th>班级</th>
                  <th>提交时间</th>
                  <th>AI / 终评</th>
                  <th>状态</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                <template v-for="s in content" :key="s.id">
                  <tr @click="router.push('/submissions/' + s.id)">
                    <td>
                      <div class="table-student">
                        <AvatarBadge :name="s.studentName" :color="s.avatarColor" :size="34" />
                        <div>
                          <div class="ts-name">{{ s.studentName }}</div>
                          <div class="ts-no">{{ s.studentNo }}</div>
                        </div>
                      </div>
                    </td>
                    <td>
                      <div style="font-weight:600;">{{ s.taskTitle }}</div>
                      <div class="ts-no">{{ s.taskCode }}</div>
                    </td>
                    <td class="muted">{{ s.className || '-' }}</td>
                    <td class="muted">{{ fmt(s.submittedAt) }}</td>
                    <td>
                      <div style="font-weight:700;">
                        <template v-if="s.scoreAvailable">
                          {{ s.totalScore != null ? s.totalScore : '-' }} → {{ s.finalScore != null ? s.finalScore : '-' }}
                        </template>
                        <template v-else-if="s.finalScore != null">— → {{ s.finalScore }}</template>
                        <template v-else>—（待人工评分）</template>
                      </div>
                    </td>
                    <td>
                      <StatusBadge :status="s.status" :label="s.statusLabel" />
                      <span v-if="s.submittedLate" class="pill pill-late">补交</span>
                      <span v-if="s.mockData" class="pill" style="background:rgba(245,158,11,.18);color:#b45309;">模拟演示数据</span>
                      <span v-else-if="s.status === 'SCORED' && !s.scoreAvailable" class="pill" style="background:rgba(245,158,11,.18);color:#b45309;">待人工评分</span>
                      <button v-if="s.history && s.history.length" class="history-toggle"
                              @click.stop="toggleHistory(s.id)">
                        历史提交 {{ s.history.length }}
                        <span class="caret" :class="{ open: isHistoryOpen(s.id) }">▾</span>
                      </button>
                    </td>
                    <td class="text-right"><AppIcon name="chevron-right" :size="16" /></td>
                  </tr>
                  <tr v-if="s.history && s.history.length && isHistoryOpen(s.id)" class="history-row">
                    <td colspan="7" class="history-cell">
                      <div class="history-head">
                        <span>历史提交（已被当前最终提交 #{{ s.id }} 取代）</span>
                      </div>
                      <div class="history-list">
                        <div v-for="h in s.history" :key="h.id" class="history-item"
                             @click.stop="router.push('/submissions/' + h.id)">
                          <span class="history-dot"></span>
                          <span class="history-time">{{ fmt(h.submittedAt) }}</span>
                          <span class="history-task">{{ h.taskCode }}</span>
                          <StatusBadge :status="h.status" :label="h.statusLabel" />
                          <span class="history-score">
                            <template v-if="h.scoreAvailable">AI/终评 {{ h.totalScore != null ? h.totalScore : '-' }} → {{ h.finalScore != null ? h.finalScore : '-' }}</template>
                            <template v-else-if="h.finalScore != null">AI/终评 — → {{ h.finalScore }}</template>
                            <template v-else>AI/终评 —（待人工评分）</template>
                          </span>
                          <span class="history-link">已被 #{{ s.id }} 取代</span>
                          <AppIcon name="chevron-right" :size="13" class="history-arrow" />
                        </div>
                      </div>
                    </td>
                  </tr>
                </template>
              </tbody>
            </table>
          </div>

          <div class="pager">
            <span class="muted" style="font-size:12.5px;">共 {{ totalElements }} 条</span>
            <div class="flex gap-8">
              <button class="btn btn-sm" :disabled="page <= 0" @click="changePage(-1)">上一页</button>
              <span class="muted" style="font-size:12.5px;align-self:center;">{{ page + 1 }} / {{ Math.max(totalPages, 1) }}</span>
              <button class="btn btn-sm" :disabled="page + 1 >= totalPages" @click="changePage(1)">下一页</button>
            </div>
          </div>
        </template>

        <EmptyState v-else icon="submissions" title="暂无提交记录"
                    :desc="isTeacher ? '可按任务、班级、状态与关键词组合筛选。' : '你还没有提交任何实训任务。'"
                    :action-text="isTeacher ? '' : '去实训任务'" @action="router.push('/tasks')" />
      </div>
    </div>

    <div v-if="showModal" class="modal-overlay" @click.self="showModal = false">
      <div class="modal">
        <div class="modal-head">
          <span class="card-title">新建模拟提交</span>
          <button class="icon-btn" @click="showModal = false"><AppIcon name="close" :size="18" /></button>
        </div>
        <div class="modal-body">
          <div v-if="modalError" class="alert-error">{{ modalError }}</div>
          <div class="field">
            <label class="label">选择实训任务</label>
            <select v-model="form.taskId" class="input">
              <option value="">请选择任务</option>
              <option v-for="t in tasks" :key="t.id" :value="t.id">
                {{ t.code }} · {{ t.title }}（{{ t.statusLabel }}）
              </option>
            </select>
          </div>
          <div class="field">
            <label class="label">代码仓库地址</label>
            <input v-model="form.repoUrl" class="input" placeholder="https://codearts.example.com/.../repo" />
          </div>
          <div class="field">
            <label class="label">Commit ID</label>
            <input v-model="form.commitId" class="input" placeholder="如 a1b2c3d（选填）" />
          </div>
          <div class="form-hint">同一任务可多次提交，成绩与统计以最后一次为准；截止后需教师开启补交。</div>
        </div>
        <div class="modal-foot">
          <button class="btn" @click="showModal = false">取消</button>
          <button class="btn btn-primary" :disabled="submitting" @click="submitNew">
            <span v-if="submitting" class="spinner"></span>{{ submitting ? '提交中...' : '创建提交' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.pill {
  display: inline-block;
  margin-left: 6px;
  padding: 2px 7px;
  border-radius: 7px;
  font-size: 10.5px;
  font-weight: 700;
}
.pill-late { background: rgba(245, 158, 11, 0.16); color: #b45309; }
.pill-dim { background: rgba(148, 163, 184, 0.18); color: #64748b; }
.history-toggle {
  margin-left: 8px;
  border: none;
  background: transparent;
  color: var(--brand-deep);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  padding: 2px 4px;
  border-radius: 6px;
  font-family: inherit;
  transition: background 0.15s ease;
}
.history-toggle:hover { background: rgba(99, 102, 241, 0.09); }
.caret {
  display: inline-block;
  margin-left: 3px;
  transition: transform 0.15s ease;
}
.caret.open { transform: rotate(180deg); }
.history-cell {
  background: rgba(99, 102, 241, 0.035);
  padding: 0 16px 12px 46px !important;
}
.history-head {
  font-size: 11.5px;
  color: var(--muted-2);
  padding: 4px 0 6px;
}
.history-list {
  border-left: 2px dashed rgba(148, 163, 184, 0.4);
  padding-left: 12px;
  margin-left: 4px;
}
.history-item {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding: 7px 10px;
  border-radius: 9px;
  cursor: pointer;
  font-size: 12px;
  color: var(--muted);
  opacity: 0.8;
  transition: background 0.15s ease, opacity 0.15s ease;
}
.history-item:hover {
  background: rgba(99, 102, 241, 0.06);
  opacity: 1;
}
.history-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #a5b4fc;
  flex: 0 0 auto;
}
.history-time { font-variant-numeric: tabular-nums; }
.history-task { font-weight: 600; color: var(--muted); }
.history-score { color: var(--muted); }
.history-link { margin-left: auto; font-size: 11px; color: var(--muted-2); }
.history-arrow { color: var(--muted-2); }
.pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
}
</style>