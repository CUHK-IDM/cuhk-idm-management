import { githubKind } from './outputs'

// 一个测试轮次只显示一次。共同执行的成员各计一份贡献。
export function records({ outputs, reports }) {
  const rounds = new Map()
  for (const r of reports) {
    if (!rounds.has(r.id)) rounds.set(r.id, {
      ...r, key: 'report-' + r.id, type: 'REPORT', people: [], passed: 0, blocked: 0, executed: 0
    })
    const item = rounds.get(r.id)
    item.people.push({ id: r.author_id || r.tester_id, name: r.author_name || r.tester_name })
    for (const k of ['passed', 'blocked', 'executed']) item[k] += Number(r[k] || 0)
  }
  return [...rounds.values(), ...outputs.map(o => ({
    ...o, key: 'output-' + o.id, type: githubKind(o.url) || o.kind,
    people: [{ id: o.author_id, name: o.author_name }]
  }))].sort((a, b) => new Date(b.created_at) - new Date(a.created_at) || b.key.localeCompare(a.key))
}

export function contributions(rows) {
  const people = new Map()
  for (const row of rows) for (const person of row.people) {
    if (!person.id) continue
    if (!people.has(person.id)) people.set(person.id, { ...person, links: 0, reports: 0 })
    people.get(person.id)[row.type === 'REPORT' ? 'reports' : 'links']++
  }
  return [...people.values()].sort((a, b) => b.links + b.reports - a.links - a.reports)
}
