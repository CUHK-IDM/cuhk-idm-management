import dayjs from 'dayjs'

export const clamp = (n, a, b) => Math.min(Math.max(n, a), b)

// 时间轴以自然日为单位，首尾日均可见。计划时间早于项目导入日时也不能截断。
export function projectPeriod({project = {}, tasks = [], events = [], sprints = [], today}) {
  let first, last
  const include = value => {
    if (!value) return
    const d = dayjs(value).startOf('day')
    if (!d.isValid()) return
    if (!first || d.isBefore(first)) first = d
    if (!last || d.isAfter(last)) last = d
  }
  include(project.start_date || project.created_time)
  include(project.end_date)
  for (const s of sprints) {
    include(s.start_date)
    include(s.end_date)
  }
  for (const t of tasks) {
    include(t.planned_start || t.created_time)
    include(t.due_time)
    include(t.baseline_due)
    include(t.archived_at)
    if (!t.archived_at && (!t.due_time || t.overdue_days > 0)) include(today)
    for (const n of t.nodes || []) {
      include(n.planned_date)
      include(n.done_at)
    }
    for (const p of t.points || []) include(p.created_at)
    for (const f of t.fails || []) include(f.concluded_at)
  }
  for (const e of events) {
    include(e.plan_day)
    include(e.date)
  }
  if (!first) include(today || new Date())
  return {first, last, days:last.diff(first, 'day')+1}
}

// 同一天及相邻几天的事件按卡片实际宽度换行，每张卡的定位点仍指向原日期。
export function arrangeEvents(items, width, cardWidth) {
  const lanes = []
  const sorted = [...items].sort((a,b) => a.x-b.x)
  let groupEnd = 0
  const cards = sorted.map((item,index) => {
    const last = Math.max(0,width-cardWidth)
    // 紧邻事件可在锚点两侧排布，尽量复用一行，卡片始终覆盖自己的日期。
    const lo = clamp(item.x-cardWidth+8,0,last)
    const hi = clamp(item.x-8,0,last)
    let lane = lanes.findIndex(end => end+7 <= hi)
    if (lane < 0) lane = lanes.length
    // 同日节点共享期望位置，只有相邻日期的节点需要向侧面避让。
    if (index === groupEnd) {
      while (groupEnd < sorted.length && sorted[groupEnd].x === item.x) groupEnd++
    }
    const next = sorted[groupEnd]
    const ideal = next && next.x-item.x < cardWidth ? lo : item.x-cardWidth/2
    const left = clamp(ideal,Math.max(lo,(lanes[lane] ?? -7)+7),hi)
    lanes[lane] = left+cardWidth
    return { ...item, left, lane }
  })
  return { cards, rows:lanes.length }
}

// 缩小时合并同一小段时间的标记，保留关键节点的名称及进展次数。
export function clusterMarks(items, minSpace) {
  const groups = []
  for (const item of [...items].sort((a,b) => a.x-b.x)) {
    const group = groups.at(-1)
    if (!group || item.x-group.x >= minSpace) groups.push({x:item.x,items:[item]})
    else group.items.push(item)
  }
  return groups.map(group => ({
    ...group, label:group.items.map(i=>i.label).join('\n'),
    main:group.items.find(i => i.kind === 'node') || group.items.find(i => i.kind === 'fail') || group.items[0]
  }))
}

export function anchoredScroll(oldScroll, offset, oldScale, newScale) {
  return (oldScroll+offset)/oldScale*newScale-offset
}
