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
        ? '已登记，未提测'
        : task.stage === 'TODO'
          ? '未开始'
          : '执行中'
      : latest.items.length
        ? '本轮已选成果'
        : missing
          ? '提测待补成果'
          : '本轮未选成果'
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
