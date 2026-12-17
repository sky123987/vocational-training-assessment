export function cloneRubric(value) {
  return JSON.parse(JSON.stringify(value || { title: '', dimensions: [] }))
}

export function emptyRubric() {
  return {
    title: '自定义评分标准',
    dimensions: [
      {
        code: 'function',
        name: '功能正确',
        weight: 100,
        color: '#6366f1',
        items: [
          { code: 'main', name: '主要功能', max: 100, metric: 'Manual' }
        ]
      }
    ]
  }
}

export function nextCode(prefix, existing) {
  const used = new Set((existing || []).map((v) => String(v || '').trim()))
  if (!used.has(prefix)) return prefix
  let n = 2
  while (used.has(`${prefix}-${n}`)) n += 1
  return `${prefix}-${n}`
}

export function dimensionItemTotal(dim) {
  return (dim.items || []).reduce((sum, item) => sum + (Number(item.max) || 0), 0)
}

export function validateRubric(value) {
  const rubric = value || {}
  const errors = []
  if (!String(rubric.title || '').trim()) errors.push('rubric 标题不能为空')
  const dimensions = Array.isArray(rubric.dimensions) ? rubric.dimensions : []
  if (!dimensions.length) errors.push('至少需要一个评分维度')
  const dimCodes = new Set()
  const globalItemCodes = new Set()
  let totalWeight = 0
  dimensions.forEach((dim, di) => {
    const label = dim.name || `维度 ${di + 1}`
    const code = String(dim.code || '').trim()
    if (!code) errors.push(`${label}：维度 code 不能为空`)
    else if (dimCodes.has(code)) errors.push(`维度 code 重复：${code}`)
    else dimCodes.add(code)
    if (!String(dim.name || '').trim()) errors.push(`维度 ${di + 1}：名称不能为空`)
    const weight = Number(dim.weight)
    if (!Number.isFinite(weight) || weight <= 0) errors.push(`${label}：权重必须大于 0`)
    else totalWeight += weight
    const items = Array.isArray(dim.items) ? dim.items : []
    if (!items.length) errors.push(`${label}：至少需要一个观测点`)
    let itemSum = 0
    items.forEach((item, ii) => {
      const itemLabel = item.name || `观测点 ${ii + 1}`
      const itemCode = String(item.code || '').trim()
      if (!itemCode) errors.push(`${label} / ${itemLabel}：观测点 code 不能为空`)
      else if (globalItemCodes.has(itemCode)) errors.push(`观测点 code 在 rubric 内必须全局唯一，重复：${itemCode}`)
      else globalItemCodes.add(itemCode)
      if (!String(item.name || '').trim()) errors.push(`${label}：观测点名称不能为空`)
      const max = Number(item.max)
      if (!Number.isFinite(max) || max <= 0) errors.push(`${label} / ${itemLabel}：分值必须大于 0`)
      else itemSum += max
    })
    if (items.length && Math.abs(itemSum - weight) > 0.01) {
      errors.push(`${label}：观测点合计 ${round(itemSum)} 与权重 ${round(weight)} 不一致`)
    }
  })
  if (Math.abs(totalWeight - 100) > 0.01) {
    errors.push(`维度权重合计必须为 100，当前为 ${round(totalWeight)}`)
  }
  return errors
}

export function normalizeRubric(value) {
  const rubric = value || {}
  return {
    title: String(rubric.title || '').trim(),
    dimensions: (Array.isArray(rubric.dimensions) ? rubric.dimensions : []).map((dim) => ({
      code: String(dim.code || '').trim(),
      name: String(dim.name || '').trim(),
      weight: Number(dim.weight),
      color: dim.color || '#6366f1',
      items: (Array.isArray(dim.items) ? dim.items : []).map((item) => ({
        code: String(item.code || '').trim(),
        name: String(item.name || '').trim(),
        max: Number(item.max),
        metric: String(item.metric || '').trim()
      }))
    }))
  }
}

export function rubricToJson(value) {
  return JSON.stringify(normalizeRubric(value))
}

function round(n) {
  return Math.round((Number(n) || 0) * 10) / 10
}
