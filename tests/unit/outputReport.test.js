import { describe, it, expect } from 'vitest'
import { taskReport, testLabel } from '../../gogoscrum-web-client/src/v3/outputReport.js'

import { contributions, records } from '../../gogoscrum-web-client/src/v3/outputFeed.js'

const first = '1585299530750930944'
const second = '1585299530750930945'
const data = {
  tasks: [
    { id: first, owner_id: 'a', stage: 'TEST' },
    { id: second, owner_id: 'a', stage: 'DEV' }
  ],
  outputs: [
    { id: 'o', issue_id: first, author_id: 'b', restricted: true, round_no: 1 },
    { id: 'n', issue_id: first, author_id: 'b' }
  ],
  rounds: [
    { id: 'r2', issue_id: first, round_no: 2 },
    { id: 'r1', issue_id: first, round_no: 1, conclusion: 'FAIL', output_ids: 'o' }
  ],
  executions: [
    { round_id: 'r1', tester_id: 'c', executed: 2, passed: 1, blocked: 1 },
    { round_id: 'r1', tester_id: 'd', executed: 1, passed: 1, blocked: 0 }
  ]
}

describe('项目成果统计', () => {
  it('保留零成果任务，区分已提测未登记、执行中及历史未记录', () => {
    const [t, other] = taskReport(data)
    expect(t.missing).toBe(true)
    expect(t.retest).toBe(true)
    expect(testLabel(t.latest)).toBe('待测试')
    expect(other.missing).toBe(false)
    expect(other.record).toBe('执行中')
    expect(taskReport({ ...data, rounds: [{ ...data.rounds[0], conclusion: 'PASS' }] })[0].record).toBe('本轮未选成果')
  })
  it('本轮选定受限成果仍计数，新链接不继承旧测试结论', () => {
    const [t] = taskReport({ ...data, rounds: data.rounds.slice(1) })
    expect(t.record).toBe('本轮已选成果')
    expect(t.extra).toBe(1)
    expect(t.latest.items.map((x) => x.id)).toEqual(['o'])
    expect(t.latest.executed).toBe(3)
    expect(t.latest.blocked).toBe(1)
  })
  it('按时间倒序展示，按登记人和测试执行人统计，共同执行一轮只生成一份报告', () => {
    const rows = records({
      outputs: data.outputs.map(o => ({...o, created_at: '2026-12-21'})),
      reports: data.executions.map(x => ({
        ...x, id: x.round_id, author_id: x.tester_id, created_at: '2026-12-22', conclusion: 'FAIL'
      }))
    })
    expect(rows).toHaveLength(3)
    expect(rows[0]).toMatchObject({type:'REPORT', passed:2, executed:3, blocked:1})
    const members = contributions(rows)
    expect(members.map(m => [m.id, m.links, m.reports])).toEqual([['b',2,0],['c',0,1],['d',0,1]])
  })
})
