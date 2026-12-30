import { describe, it, expect } from 'vitest'
import { flags, stepIndex, boardIntent, STATUS, STEPS, plain, taskKind, taskStatus, taskStep, taskSteps } from '../../gogoscrum-web-client/src/v3/rules.js'

describe('事务和开发任务分流', () => {
  it('未指定类型的旧任务即使没有需求也保留开发流程', () => {
    const task = { status: 'ARCHIVED', requirement_id: null }
    expect(taskKind(task)).toBe('开发任务')
    expect(taskSteps(task)).toEqual(STEPS)
    expect(taskStatus(task)).toBe('已归档')
    expect(boardIntent('DEV', 'ARCHIVED', 'DEVELOPMENT')).toBe('')
  })
  it('事务允许直接完成，不能拖入测试和待归档列', () => {
    const task = { task_mode: 'GENERAL', status: 'ARCHIVED' }
    expect(taskSteps(task).map(s => s[1])).toEqual(['未开始', '执行中', '已完成'])
    expect(taskStep(task)).toBe(taskSteps(task).length)
    expect(taskStatus(task)).toBe('已完成')
    for (const status of ['TODO', 'DEV']) {
      expect(boardIntent(status, 'ARCHIVED', 'GENERAL')).toBe('finish')
      expect(boardIntent(status, 'TEST', 'GENERAL')).toBe('')
      expect(boardIntent(status, 'WAIT_ARCHIVE', 'GENERAL')).toBe('')
    }
    expect(boardIntent('ARCHIVED', 'DEV', 'GENERAL')).toBe('reopen')
  })
})

describe('V3 任务状态', () => {
  it('四个固定阶段加子状态映射到五步进度', () => {
    expect(STEPS.map((s) => s[1])).toEqual(['未开始', '执行中', '测试', '待归档', '已归档'])
    expect(['TODO', 'DEV', 'WAIT_TEST', 'TESTING', 'WAIT_ARCHIVE', 'ARCHIVED'].map(stepIndex)).toEqual([0, 1, 2, 2, 3, 4])
    expect(stepIndex('UNKNOWN')).toBe(0)
    for (const k of ['TODO', 'DEV', 'WAIT_TEST', 'TESTING', 'WAIT_ARCHIVE', 'ARCHIVED', 'CANCELLED']) expect(STATUS[k].name).toBeTruthy()
  })
})

describe('V3 看板拖拽', () => {
  it('只允许合法的下一步', () => {
    expect(boardIntent('TODO', 'DEV')).toBe('start')
    expect(boardIntent('DEV', 'TEST')).toBe('complete')
    expect(boardIntent('WAIT_TEST', 'TEST')).toBe('startTest')
    expect(boardIntent('TESTING', 'WAIT_ARCHIVE')).toBe('test')
    expect(boardIntent('WAIT_ARCHIVE', 'ARCHIVED')).toBe('archive')
    expect(boardIntent('WAIT_ARCHIVE', 'DEV')).toBe('reject')
    expect(boardIntent('ARCHIVED', 'DEV')).toBe('reopen')
  })
  it('跳步、倒退和同列移动都不允许', () => {
    for (const [s, c] of [
      ['TODO', 'TEST'],
      ['TODO', 'ARCHIVED'],
      ['DEV', 'ARCHIVED'],
      ['DEV', 'TODO'],
      ['WAIT_TEST', 'ARCHIVED'],
      ['TESTING', 'DEV'],
      ['ARCHIVED', 'TODO'],
      ['DEV', 'DEV'],
      ['CANCELLED', 'DEV']
    ])
      expect(boardIntent(s, c)).toBe('')
  })
})

describe('V3 任务标记', () => {
  it('延期优先于即将到期，并叠加阻塞、停滞、曾延期、设计变更', () => {
    const f = flags({ overdue_days: 2, due_in_days: 0, blocked: true, stale_days: 3, was_overdue: false, design_changed_from: 1 })
    expect(f.map((x) => x.text)).toEqual(['延期 2 天', '阻塞', '3 天无进展', '设计已变更'])
  })
  it('今天到期与几天后到期', () => {
    expect(flags({ overdue_days: 0, due_in_days: 0 })[0].text).toBe('今天到期')
    expect(flags({ overdue_days: 0, due_in_days: 2 })[0].text).toBe('2 天后到期')
  })
  it('正常任务没有标记', () => {
    expect(flags({ overdue_days: 0, due_in_days: -1, blocked: false, stale_days: 0 })).toEqual([])
  })
  it('进展摘要去掉富文本标签', () => {
    expect(plain('<p>完成&nbsp;导出</p><p>接口</p>')).toBe('完成 导出 接口')
    expect(plain(null)).toBe('')
  })
})
