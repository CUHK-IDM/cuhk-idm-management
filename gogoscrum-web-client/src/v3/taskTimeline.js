import dayjs from 'dayjs'

const transitions = new Set(['FLOW', 'TEST', 'BLOCK', 'UNBLOCK'])
const week = '日一二三四五六'

// 时间只精确到秒。批量导入时让创建和归档落在同一秒的两端，其他同秒事件保持接口顺序。
function boundary(x) {
  if (x.kind !== 'FLOW') return 0
  if (!x.from && x.to === 'TODO') return -1
  return x.to === 'DONE' ? 1 : 0
}

export function groupTimeline(items, filter = 'all', oldest = false, now = dayjs()) {
  const days = new Map()
  const records = items.flatMap((x, index) => {
    if (filter === 'progress' && x.kind !== 'PROGRESS') return []
    if (filter === 'key' && !(x.kind === 'PROGRESS' && x.milestone_name && !x.withdrawn)) return []
    if (filter === 'flow' && !transitions.has(x.kind)) return []
    const at = dayjs(x.at ?? null)
    return [{ x, at, key: x.kind + '-' + (x.id ?? x.round_id ?? index) }]
  })
  records.sort((a, b) => {
    if (!a.at.isValid() || !b.at.isValid()) return Number(b.at.isValid()) - Number(a.at.isValid())
    return (oldest ? 1 : -1) * (a.at.valueOf() - b.at.valueOf() || boundary(a.x) - boundary(b.x))
  })
  for (const { x, at, key } of records) {
    const valid = at.isValid()
    const date = valid ? at.format('YYYY-MM-DD') : 'unknown'
    if (!days.has(date)) {
      const relative = at.isSame(now, 'day') ? '今天' : at.isSame(now.subtract(1, 'day'), 'day') ? '昨天' : ''
      const label = valid ? at.format(at.isSame(now, 'year') ? 'M月D日' : 'YYYY年M月D日') : '未记录时间'
      days.set(date, { date, label, weekday: valid ? '周' + week[at.day()] : '', relative, events: [] })
    }
    days.get(date).events.push({ x, key, time: valid ? at.format('HH:mm') : '—' })
  }
  return Array.from(days.values())
}
