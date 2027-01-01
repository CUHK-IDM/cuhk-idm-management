export const kinds = {
  MEETING: '会议',
  TRAINING: '培训',
  SIGNING: '签约',
  REVIEW: '评审',
  MILESTONE: '里程碑',
  RELEASE: '上线',
  OTHER: '其他'
}

export const managesEvents = (me) => me.can.curateMilestones || me.menus.includes('overview')
export function timeline({ nodes, stories, today, attachments = [], originals = [] }) {
  const archives = new Map()
  for (const f of originals) {
    if (!archives.has(f.event_id)) archives.set(f.event_id, { id:f.folder_id, name:f.folder_name, files:[] })
    if (f.id) archives.get(f.event_id).files.push(f)
  }
  const files = new Map()
  for (const f of attachments) {
    const key = f.sprint_id ? 's' + f.sprint_id : 'e' + f.event_id
    if (!files.has(key)) files.set(key, [])
    files.get(key).push(f)
  }
  const media = new Map(stories.map((m) => [m.sprint_id ? 's' + m.sprint_id : 'e' + m.event_id, m]))
  const names = new Map(nodes.filter((n) => n.kind === 'SPRINT').map((n) => [n.id, n.name]))
  return nodes
    .map((n) => {
      const sprint = n.kind === 'SPRINT'
      const key = (sprint ? 's' : 'e') + n.id
      const story = media.get(key) || {}
      const date = n.actual_day || n.plan_day
      const past = date && date < today
      const state = n.actual_day
        ? '已完成'
        : past
          ? sprint
            ? '已到期'
            : '待确认'
          : sprint && n.start_day && n.start_day <= today
            ? '进行中'
            : date === today
              ? '今天'
              : date
                ? '计划中'
                : '待排期'
      const percent = n.total ? Math.round((100 * n.finished) / n.total) : 0
      return {
        ...story,
        ...n,
        key,
        sprint,
        state,
        date,
        percent,
        related: names.get(n.sprint_id),
        archive: sprint ? null : archives.get(n.id),
        files: files.get(key) || [],
        photos: story.photo_ids?.split(',') || []
      }
    })
    .sort(
      (a, b) =>
        (a.date || '9999').localeCompare(b.date || '9999') ||
        Number(a.sprint) - Number(b.sprint) ||
        a.key.localeCompare(b.key)
    )
}
