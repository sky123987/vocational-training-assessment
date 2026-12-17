<script setup>
import { computed, ref } from 'vue'
import {
  cloneRubric,
  dimensionItemTotal,
  nextCode,
  validateRubric
} from '../utils/rubric'

const props = defineProps({
  modelValue: {
    type: Object,
    default: () => ({ title: '', dimensions: [] })
  },
  templates: {
    type: Object,
    default: () => ({})
  }
})
const emit = defineEmits(['update:modelValue'])
const selectedTemplate = ref('')

const metricOptions = [
  'SSIM', 'Playwright', 'Static Analysis', 'ESLint', 'Lighthouse', 'axe', 'Git',
  'JUnit', 'SonarQube', 'Maven', 'Actuator', 'EXPLAIN', 'SQL', 'Diff', 'Manual', 'Review'
]

const rubric = computed(() => props.modelValue || { title: '', dimensions: [] })
const errors = computed(() => validateRubric(rubric.value))
const totalWeight = computed(() =>
  (rubric.value.dimensions || []).reduce((sum, dim) => sum + (Number(dim.weight) || 0), 0)
)

function applyTemplate() {
  const code = selectedTemplate.value
  const tpl = code && props.templates[code]
  if (!tpl) return
  const copy = cloneRubric(tpl)
  emit('update:modelValue', copy)
  selectedTemplate.value = ''
}

function allItemCodes() {
  const codes = []
  ;(rubric.value.dimensions || []).forEach((d) => (d.items || []).forEach((it) => codes.push(it.code)))
  return codes
}

function addDimension() {
  const dimensions = rubric.value.dimensions || []
  const code = nextCode('dim', dimensions.map((d) => d.code))
  dimensions.push({
    code,
    name: '新评分维度',
    weight: 0,
    color: '#6366f1',
    items: [{ code: nextCode('item', allItemCodes()), name: '新观测点', max: 0, metric: 'Manual' }]
  })
}

function removeDimension(index) {
  rubric.value.dimensions.splice(index, 1)
}

function addItem(dim) {
  const items = dim.items || []
  items.push({
    code: nextCode('item', allItemCodes()),
    name: '新观测点',
    max: 0,
    metric: 'Manual'
  })
}

function removeItem(dim, index) {
  dim.items.splice(index, 1)
}

function itemTotal(dim) {
  return Math.round(dimensionItemTotal(dim) * 10) / 10
}

function round(n) {
  return Math.round((Number(n) || 0) * 10) / 10
}

defineExpose({ errors })
</script>

<template>
  <div class="rubric-editor">
    <div class="rubric-head">
      <div class="field grow">
        <label class="label">评分标准名称</label>
        <input v-model="rubric.title" class="input" placeholder="如 Web 前端开发实训" />
      </div>
      <div class="field template-field">
        <label class="label">从模板导入</label>
        <select v-model="selectedTemplate" class="input" @change="applyTemplate">
          <option value="">选择模板（可覆盖当前 rubric）</option>
          <option v-for="(tpl, code) in templates" :key="code" :value="code">
            {{ code }} · {{ tpl.title }}
          </option>
        </select>
      </div>
    </div>

    <div class="rubric-summary">
      <span class="chip">维度 {{ rubric.dimensions.length }} 个</span>
      <span class="chip" :class="{ 'chip-danger': Math.abs(totalWeight - 100) > 0.01 }">
        维度权重合计 {{ round(totalWeight) }} / 100
      </span>
      <button type="button" class="btn btn-sm" @click="addDimension">＋ 添加维度</button>
    </div>

    <div v-if="errors.length" class="alert-error">
      <div v-for="(msg, i) in errors" :key="i">· {{ msg }}</div>
    </div>

    <div v-for="(dim, di) in rubric.dimensions" :key="di" class="dim-card">
      <div class="dim-title">
        <b>维度 {{ di + 1 }}</b>
        <button type="button" class="btn btn-sm btn-danger" @click="removeDimension(di)">删除维度</button>
      </div>
      <div class="dim-grid">
        <div class="field">
          <label class="label">code</label>
          <input v-model="dim.code" class="input" placeholder="如 function" />
        </div>
        <div class="field">
          <label class="label">名称</label>
          <input v-model="dim.name" class="input" placeholder="维度名称" />
        </div>
        <div class="field">
          <label class="label">权重</label>
          <input v-model.number="dim.weight" type="number" min="0" step="0.5" class="input" />
        </div>
        <div class="field color-field">
          <label class="label">颜色</label>
          <input v-model="dim.color" type="color" class="input color-input" />
        </div>
      </div>

      <div class="item-table-head">
        <span>观测点</span>
        <span>code</span>
        <span>名称</span>
        <span>分值</span>
        <span>metric</span>
        <span></span>
      </div>
      <div v-for="(item, ii) in dim.items" :key="ii" class="item-row">
        <span class="item-index">{{ ii + 1 }}</span>
        <input v-model="item.code" class="input" placeholder="code" />
        <input v-model="item.name" class="input" placeholder="观测点名称" />
        <input v-model.number="item.max" type="number" min="0" step="0.5" class="input" />
        <input v-model="item.metric" class="input" list="rubric-metric-options" placeholder="选择或输入 metric" />
        <button type="button" class="btn btn-sm btn-danger" @click="removeItem(dim, ii)">删除</button>
      </div>
      <div class="item-foot">
        <span class="muted">本维度观测点合计 {{ itemTotal(dim) }} / 权重 {{ round(dim.weight) }}</span>
        <button type="button" class="btn btn-sm" @click="addItem(dim)">＋ 添加观测点</button>
      </div>
    </div>
    <datalist id="rubric-metric-options">
      <option v-for="m in metricOptions" :key="m" :value="m" />
    </datalist>
  </div>
</template>

<style scoped>
.rubric-editor {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.rubric-head {
  display: flex;
  gap: 12px;
  align-items: flex-end;
}
.rubric-head .template-field {
  width: 280px;
  flex: 0 0 auto;
}
.rubric-summary {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.chip-danger {
  color: #b42318;
  background: #fef3f2;
}
.dim-card {
  border: 1px solid #e8ecf5;
  border-radius: 12px;
  padding: 12px;
  background: #fafbff;
}
.dim-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}
.dim-grid {
  display: grid;
  grid-template-columns: 1fr 1.4fr 90px 70px;
  gap: 10px;
}
.color-input {
  padding: 2px;
  height: 38px;
}
.item-table-head,
.item-row {
  display: grid;
  grid-template-columns: 24px 1fr 1.4fr 80px 1.1fr 68px;
  gap: 8px;
  align-items: center;
}
.item-table-head {
  font-size: 12px;
  color: var(--muted);
  margin: 8px 0 4px;
}
.item-row .input {
  padding: 7px 9px;
}
.item-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 8px;
}
.item-index {
  color: var(--muted);
  font-size: 12px;
  text-align: center;
}
.btn-danger {
  color: #b42318;
}
@media (max-width: 900px) {
  .rubric-head {
    flex-direction: column;
    align-items: stretch;
  }
  .rubric-head .template-field {
    width: auto;
  }
  .dim-grid,
  .item-table-head,
  .item-row {
    grid-template-columns: 1fr 1fr;
  }
  .item-table-head {
    display: none;
  }
  .item-index {
    display: none;
  }
}
</style>
