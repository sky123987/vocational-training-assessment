<script setup>
import { ref, computed, onMounted } from 'vue'
import { useAuth } from '../store/auth'
import api, { errorMessage } from '../api'
import AppIcon from '../components/AppIcon.vue'
import EmptyState from '../components/EmptyState.vue'

const auth = useAuth()
const isTeacher = computed(() => auth.isTeacher.value)

const loading = ref(true)
const error = ref('')
const content = ref([])
const totalElements = ref(0)
const totalPages = ref(0)
const page = ref(0)
const size = 20
const action = ref('')
const result = ref('')
const expandedId = ref(null)

const actionOptions = [
  { value: '', label: '全部动作' },
  { value: 'CREATE', label: '创建' },
  { value: 'PUBLISH', label: '发布' },
  { value: 'UPDATE', label: '编辑' },
  { value: 'CLOSE', label: '截止' },
  { value: 'ARCHIVE', label: '归档' },
  { value: 'DRAFT', label: '转草稿' },
  { value: 'DEADLINE', label: '修改截止' },
  { value: 'LATE', label: '补交开关' },
  { value: 'REVIEW', label: '复核' },
  { value: 'LOGIN', label: '登录' },
  { value: 'REGISTER', label: '注册' },
  { value: 'LOGOUT', label: '登出' },
  { value: 'ACCESS', label: '访问/越权' }
]

const resultOptions = [
  { value: '', label: '全部结果' },
  { value: 'SUCCESS', label: '成功' },
  { value: 'FAILURE', label: '失败' },
  { value: 'DENIED', label: '被拒绝' }
]

const actionLabels = Object.fromEntries(actionOptions.map((o) => [o.value, o.label]))
const resultLabels = Object.fromEntries(resultOptions.map((o) => [o.value, o.label]))

function actionLabel(v) {
  return actionLabels[v] || v || '-'
}
function resultLabel(v) {
  return resultLabels[v] || v || '-'
}
function roleLabel(r) {
  if (r === 'TEACHER') return '教师'
  if (r === 'STUDENT') return '学生'
  if (r === 'ADMIN') return '管理员'
  return r || '-'
}

async function fetchList() {
  loading.value = true
  error.value = ''
  try {
    const params = { page: page.value, size }
    if (action.value) params.action = action.value
    if (result.value) params.result = result.value
    const res = await api.get('/audit', { params })
    content.value = res.data.content || []
    totalElements.value = res.data.totalElements || 0
    totalPages.value = res.data.totalPages || 0
  } catch (e) {
    error.value = errorMessage(e, '加载审计日志失败')
  } finally {
    loading.value = false
  }
}

function applyFilter() {
  page.value = 0
  expandedId.value = null
  fetchList()
}

function changePage(delta) {
  const next = page.value + delta
  if (next < 0 || next >= totalPages.value) return
  page.value = next
  fetchList()
}

function pretty(detailJson) {
  if (!detailJson) return '-'
  try {
    return JSON.stringify(JSON.parse(detailJson), null, 2)
  } catch (e) {
    return detailJson
  }
}

function fmt(dt) {
  if (!dt) return '-'
  return new Date(dt).toLocaleString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' })
}

function resultClass(r) {
  if (r === 'DENIED' || r === 'FAILURE') return 'result-bad'
  return 'result-ok'
}

onMounted(fetchList)
</script>

<template>
  <div>
    <div class="page-head">
      <div>
        <div class="page-title">审计日志</div>
        <div class="page-sub">共 {{ totalElements }} 条 · 第 {{ page + 1 }} / {{ Math.max(totalPages, 1) }} 页</div>
      </div>
    </div>

    <div v-if="!isTeacher" class="card card-body">
      <p class="muted">仅教师可查看审计日志。</p>
    </div>

    <template v-else>
      <div v-if="error" class="alert-error">{{ error }}</div>

      <div class="card">
        <div class="card-body">
          <div class="toolbar audit-toolbar">
            <div class="audit-filters">
              <div class="audit-field">
                <span class="audit-label">动作类型</span>
                <div class="audit-select-wrap">
                  <select v-model="action" class="audit-select" @change="applyFilter">
                    <option v-for="o in actionOptions" :key="o.value" :value="o.value">{{ o.label }}</option>
                  </select>
                  <AppIcon name="chevron-right" :size="14" class="audit-arrow" />
                </div>
              </div>

              <div class="audit-field">
                <span class="audit-label">执行结果</span>
                <div class="audit-select-wrap">
                  <select v-model="result" class="audit-select audit-select-sm" @change="applyFilter">
                    <option v-for="o in resultOptions" :key="o.value" :value="o.value">{{ o.label }}</option>
                  </select>
                  <AppIcon name="chevron-right" :size="14" class="audit-arrow" />
                </div>
              </div>
            </div>

            <button class="btn btn-sm audit-refresh" @click="applyFilter">刷新</button>
          </div>

          <div v-if="loading">
            <div v-for="n in 6" :key="n" class="skeleton skeleton-row"></div>
          </div>

          <template v-else-if="content.length">
            <div class="table-scroll">
              <table class="data-table">
                <thead>
                  <tr>
                    <th>时间</th>
                    <th>操作者</th>
                    <th>角色</th>
                    <th>动作</th>
                    <th>资源</th>
                    <th>结果</th>
                    <th>traceId</th>
                    <th>clientIp</th>
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  <template v-for="a in content" :key="a.id">
                    <tr @click="expandedId = expandedId === a.id ? null : a.id">
                      <td class="muted" style="white-space:nowrap;">{{ fmt(a.occurredAt) }}</td>
                      <td>{{ a.actorUserId || '-' }}</td>
                      <td>{{ roleLabel(a.actorRole) }}</td>
                      <td style="font-weight:600;">{{ actionLabel(a.action) }}</td>
                      <td>{{ a.resourceType }}{{ a.resourceId ? ' #' + a.resourceId : '' }}</td>
                      <td><span class="result-badge" :class="resultClass(a.result)">{{ resultLabel(a.result) }}</span></td>
                      <td class="muted" style="font-size:11.5px;">{{ a.traceId || '-' }}</td>
                      <td class="muted">{{ a.clientIp || '-' }}</td>
                      <td class="text-right"><AppIcon name="chevron-right" :size="15"
                            :style="{ transform: expandedId === a.id ? 'rotate(90deg)' : 'none', transition: 'transform .15s' }" /></td>
                    </tr>
                    <tr v-if="expandedId === a.id">
                      <td colspan="9" style="background:rgba(99,102,241,.05);">
                        <div class="detail-json">
                          <div class="muted" style="font-size:12px;margin-bottom:6px;">detailJson（已脱敏）</div>
                          <pre>{{ pretty(a.detailJson) }}</pre>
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

          <EmptyState v-else icon="shield" title="暂无审计记录" desc="登录、任务操作、复核与越权访问都会记录在这里。" />
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.audit-toolbar {
  align-items: flex-end;
  margin-bottom: 18px;
}
.audit-filters {
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
  align-items: flex-end;
}
.audit-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.audit-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--muted);
  letter-spacing: 0.02em;
  transition: color 0.16s ease;
}
.audit-field:focus-within .audit-label {
  color: var(--brand-deep);
}
.audit-select-wrap {
  position: relative;
  display: flex;
  align-items: center;
}
.audit-select {
  appearance: none;
  -webkit-appearance: none;
  min-width: 190px;
  height: 42px;
  padding: 0 42px 0 14px;
  border-radius: 13px;
  border: 1px solid rgba(148, 163, 184, 0.3);
  background: rgba(255, 255, 255, 0.66);
  backdrop-filter: blur(12px) saturate(150%);
  color: var(--ink);
  font-size: 13.5px;
  font-weight: 600;
  font-family: inherit;
  cursor: pointer;
  box-shadow: 0 4px 14px rgba(30, 41, 59, 0.06), inset 0 1px 0 rgba(255, 255, 255, 0.85);
  transition: background 0.16s ease, border-color 0.16s ease, box-shadow 0.16s ease, transform 0.16s ease;
}
.audit-select:hover {
  background: rgba(255, 255, 255, 0.92);
  border-color: rgba(99, 102, 241, 0.42);
  box-shadow: 0 8px 20px rgba(79, 70, 229, 0.13), inset 0 1px 0 rgba(255, 255, 255, 0.9);
  transform: translateY(-1px);
}
.audit-select:focus {
  outline: none;
  background: #fff;
  border-color: rgba(99, 102, 241, 0.7);
  box-shadow: 0 0 0 4px rgba(99, 102, 241, 0.15), inset 0 1px 0 rgba(255, 255, 255, 0.95);
}
.audit-select option {
  color: #0f172a;
  background: #ffffff;
  font-weight: 500;
}
.audit-select-sm {
  min-width: 160px;
}
.audit-arrow {
  position: absolute;
  right: 14px;
  color: var(--muted);
  transform: rotate(90deg);
  pointer-events: none;
  transition: color 0.16s ease;
}
.audit-field:focus-within .audit-arrow {
  color: var(--brand);
}
.audit-refresh {
  height: 42px;
  padding: 0 18px;
  border-radius: 13px;
}

.result-badge {
  display: inline-block;
  padding: 2px 9px;
  border-radius: 8px;
  font-size: 11.5px;
  font-weight: 700;
}
.result-ok { background: rgba(16, 185, 129, 0.15); color: #047857; }
.result-bad { background: rgba(239, 68, 68, 0.13); color: #b91c1c; }
.detail-json pre {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ink-soft);
  white-space: pre-wrap;
  word-break: break-all;
  font-family: 'JetBrains Mono', 'Cascadia Code', Consolas, monospace;
}
.pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
}
@media (max-width: 640px) {
  .audit-select,
  .audit-select-sm {
    min-width: 100%;
  }
  .audit-field,
  .audit-select-wrap {
    width: 100%;
  }
  .audit-filters {
    width: 100%;
  }
}
</style>