import { describe, it, expect } from 'vitest'
import { groupTimeline } from '../../gogoscrum-web-client/src/v3/taskTimeline.js'

describe('任务动态时间轴', () => {
  const events = [
    { kind: 'COMMENT', at: '2025-02-10T00:00:00', id: '1585299530750930944' },
    { kind: 'FLOW', at: '2025-02-09T23:59:00' },
    { kind: 'PROGRESS', at: '2025-02-10T08:35:00', id: '1585299530750930945', milestone_name: '发布' },
    { kind: 'TEST', at: '2025-02-10T08:35:00', round_id: '1' },
    { kind: 'PROGRESS', at: null, withdrawn: true, milestone_name: '撤回节点' }
  ]
  it('按天跨午夜排序，同一时刻保持稳定，未知时间放在末尾', () => {
    const days = groupTimeline(events)
    expect(days.map((d) => d.date)).toEqual(['2025-02-10', '2025-02-09', 'unknown'])
    expect(days[0].events.map((e) => e.time)).toEqual(['08:35', '08:35', '00:00'])
    expect(days[0].events[0].x.id).toBe('1585299530750930945')
    const ordered = groupTimeline(events, 'all', true)
    expect(ordered[0].events[0].x.kind).toBe('FLOW')
    expect(ordered[1].events.map((e) => e.x.kind)).toEqual(['COMMENT', 'PROGRESS', 'TEST'])
    expect(ordered[2].label).toBe('未记录时间')
    expect(events[0].kind).toBe('COMMENT')
  })
  it('同一秒的创建和归档应出现在两端', () => {
    const rows = [{ kind: 'PROGRESS' }, { kind: 'FLOW', to: 'TODO' }, { kind: 'FLOW', from: 'TEST', to: 'DONE' }].map(
      (x) => ({ ...x, at: '2025-02-10T08:35:00' })
    )
    expect(groupTimeline(rows)[0].events.map((e) => e.x.to)).toEqual(['DONE', undefined, 'TODO'])
    expect(groupTimeline(rows, 'all', true)[0].events[0].x.to).toBe('TODO')
  })
  it('关键节点排除已撤回节点和评论，普通进展与流转分开', () => {
    const kinds = (f) => groupTimeline(events, f).flatMap((d) => d.events.map((e) => e.x.kind))
    expect(kinds('key')).toEqual(['PROGRESS'])
    expect(kinds('flow')).toEqual(['TEST', 'FLOW'])
    expect(kinds('progress')).toEqual(['PROGRESS', 'PROGRESS'])
    expect(groupTimeline([], 'all')).toEqual([])
    expect(groupTimeline([{ kind: 'COMMENT' }], 'key')).toEqual([])
  })
})
