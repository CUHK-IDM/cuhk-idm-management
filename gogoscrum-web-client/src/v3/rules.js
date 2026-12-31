// V3 显示常量与业务显示规则：纯函数，没有任何依赖，便于单元测试。

// ---------- 显示常量 ----------
export const STATUS = {
  TODO: { name: '未开始', color: '#8c939d', tag: 'info' },
  DEV: { name: '执行中', color: '#3a7bd5', tag: 'primary' },
  WAIT_TEST: { name: '待测试', color: '#8e6bd8', tag: '' },
  TESTING: { name: '测试中', color: '#7347c9', tag: '' },
  WAIT_ARCHIVE: { name: '待归档', color: '#11979b', tag: 'success' },
  ARCHIVED: { name: '已归档', color: '#3a9d5d', tag: 'success' },
  CANCELLED: { name: '已取消', color: '#b0b3b8', tag: 'info' }
}
export const STEPS = [
  ['TODO', '未开始'],
  ['DEV', '执行中'],
  ['TEST', '测试'],
  ['WAIT_ARCHIVE', '待归档'],
  ['ARCHIVED', '已归档']
]
export const stepIndex = (s) => ({ TODO: 0, DEV: 1, WAIT_TEST: 2, TESTING: 2, WAIT_ARCHIVE: 3, ARCHIVED: 4 })[s] ?? 0
export const REQ_STATUS = {
  DESIGNING: { name: '待设计', tag: 'warning' },
  REVIEWING: { name: '待评审', tag: 'danger' },
  DESIGNED: { name: '设计已归档', tag: 'primary' },
  IN_PROGRESS: { name: '实施中', tag: '' },
  DONE: { name: '已完成', tag: 'success' },
  CLOSED: { name: '已关闭', tag: 'info' }
}
export const PRIORITY = {
  CRITICAL: { name: '紧急', color: '#e5484d' },
  MAJOR: { name: '高', color: '#f08c00' },
  NORMAL: { name: '普通', color: '#3a7bd5' },
  LOW: { name: '低', color: '#a0a4ab' },
  TRIVIAL: { name: '低', color: '#a0a4ab' }
}
export const ROLE = { PM: '项目经理', ASSISTANT: '项目助理', PRODUCT: '产品经理', LEAD: '组长', DEV: '开发', TEST: '测试', GUEST: '访客' }
export const SOURCES = ['客户沟通', '项目需要', '产品迭代', '其他']

// ---------- 任务标记 ----------
/** 任务标记：延期、即将到期、阻塞、停滞、曾延期。 */
export function flags(t) {
  const out = []
  if (t.overdue_days > 0) out.push({ text: '延期 ' + t.overdue_days + ' 天', type: 'danger' })
  else if (t.due_in_days >= 0) out.push({ text: t.due_in_days === 0 ? '今天到期' : t.due_in_days + ' 天后到期', type: 'warning' })
  if (t.blocked) out.push({ text: '阻塞', type: 'danger' })
  if (t.stale_days > 0) out.push({ text: t.stale_days + ' 天无进展', type: 'info' })
  if (t.was_overdue) out.push({ text: '曾延期', type: 'info' })
  if (t.design_changed_from) out.push({ text: '设计已变更', type: 'warning' })
  return out
}
export const plain = (html) => (html || '').replace(/<[^>]+>/g, ' ').replace(/&nbsp;/g, ' ').replace(/\s+/g, ' ').trim()

// ---------- 看板拖拽 ----------
/** 看板只允许拖到合法的下一步，返回在任务详情中打开的操作；其余移动返回空。最终仍由服务端校验。 */
export const BOARD_MOVES = {
  'TODO>DEV': 'start',
  'DEV>TEST': 'complete',
  'WAIT_TEST>TEST': 'startTest',
  'TESTING>WAIT_ARCHIVE': 'test',
  'WAIT_ARCHIVE>ARCHIVED': 'archive',
  'WAIT_ARCHIVE>DEV': 'reject',
  'ARCHIVED>DEV': 'reopen'
}
export const isGeneral = t => t?.task_mode === 'GENERAL'
export const directFinish = t => isGeneral(t) || !!t?.direct_finish
export const taskKind = t => isGeneral(t) ? '事务任务' : '开发任务'
export const taskStatus = t => directFinish(t) && t.status === 'ARCHIVED' ? '已完成' : STATUS[t.status]?.name
export const taskSteps = t => directFinish(t) ? [STEPS[0], STEPS[1], ['ARCHIVED','已完成']] : STEPS
export const taskStep = t => directFinish(t) && t.status === 'ARCHIVED' ? 3 : stepIndex(t.status)
export function boardIntent(status, column, mode) {
  if (mode === 'GENERAL') {
    if (column === 'ARCHIVED' && ['TODO', 'DEV'].includes(status)) return 'finish'
    if (column === 'TEST' || column === 'WAIT_ARCHIVE') return ''
  }
  return BOARD_MOVES[status + '>' + column] || ''
}
