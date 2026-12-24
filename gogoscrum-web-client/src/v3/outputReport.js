// 聚合按字符串 ID 关联。提测的选定范围与后续新增成果分开计算。
const ids = (value) => (value ? String(value).split(',') : [])
function by(rows, field) {
  const index = new Map()
  for (const row of rows) {
    if (!index.has(row[field])) index.set(row[field], [])
    index.get(row[field]).push(row)
  }
  return (id) => index.get(id) || []
}

export function taskReport(data) {
  const outputs = by(data.outputs, 'issue_id')
  const rounds = by(data.rounds, 'issue_id')
  const executions = by(data.executions, 'round_id')
  return data.tasks.map((task) => {
    const items = outputs(task.id)
    const history = rounds(task.id).map((r) => {
      const people = executions(r.id)
      const sum = (key) => people.reduce((n, person) => n + Number(person[key] || 0), 0)
      const selected = ids(r.output_ids)
      return {
        ...r,
        people,
        executed: sum('executed'),
        passed: sum('passed'),
        blocked: sum('blocked'),
        items: items.filter((item) => selected.includes(item.id))
      }
    })
    const [latest, previous] = history
    const retest = !!latest && !latest.conclusion && previous?.conclusion === 'FAIL'
    const missing = !!latest && !latest.items.length && !latest.conclusion
    const record = !latest
      ? items.length
        ? '阶段成果'
        : task.stage === 'TODO'
          ? '未开始'
          : '执行中'
      : latest.items.length
        ? '本轮已关联'
        : missing
          ? '本轮待补充'
          : '本轮未记录'
    const people = new Set([task.owner_id, ...ids(task.collaborator_ids), ...items.map((o) => o.author_id)])
    for (const round of history) {
      people.add(round.tester_id)
      for (const person of round.people) people.add(person.tester_id)
    }
    return {
      ...task,
      items,
      history,
      latest,
      people,
      record,
      missing,
      retest,
      failed: latest?.conclusion === 'FAIL',
      extra: latest ? items.filter((o) => !o.round_no && !latest.items.some((x) => x.id === o.id)).length : 0
    }
  })
}

export function testLabel(r) {
  if (!r) return '未提测'
  if (r.conclusion) return r.conclusion === 'PASS' ? '测试通过' : '测试退回'
  return r.started_at ? '测试中' : '待测试'
}

export const columns = [
  ['owned', '负责任务'],
  ['submitted', '已提测'],
  ['linked', '本轮已关联'],
  ['missing', '待补充'],
  ['delivered', '本人交付任务'],
  ['tested', '参与已出结论轮次'],
  ['cases', '执行用例']
]

export function memberReport(tasks, roster = []) {
  const rows = new Map()
  function member(id, name) {
    if (!rows.has(id)) rows.set(id, { id, name, metrics: Object.fromEntries(columns.map(([k]) => [k, 0])), drill: {} })
    return rows.get(id)
  }
  for (const user of roster) if (!user.roles.includes('GUEST')) member(user.user_id, user.nickname)
  function add(row, metric, task, count = 1) {
    row.metrics[metric] += count
    row.drill[metric] ??= new Set()
    row.drill[metric].add(task.id)
  }
  for (const task of tasks) {
    if (task.owner_id) {
      const owner = member(task.owner_id, task.owner_name)
      add(owner, 'owned', task)
      if (task.latest) add(owner, 'submitted', task)
      if (task.latest?.items.length) add(owner, 'linked', task)
      if (task.missing) add(owner, 'missing', task)
    }
    const authors = new Set()
    for (const item of task.items) {
      if (!item.author_id || authors.has(item.author_id)) continue
      authors.add(item.author_id)
      add(member(item.author_id, item.author_name), 'delivered', task)
    }
    for (const round of task.history) {
      for (const person of round.people) {
        const tester = member(person.tester_id, person.tester_name)
        add(tester, 'cases', task, Number(person.executed))
        if (round.conclusion) add(tester, 'tested', task)
      }
    }
  }
  return [...rows.values()].sort((a, b) => Number(!Object.keys(a.drill).length) - Number(!Object.keys(b.drill).length))
}
