export const names = { REQUIREMENT: '需求', TASK: '任务', BUG: '缺陷' }
export const states = { PLANNED: '计划中', READY: '可发布', PUBLISHED: '已上线', ROLLED_BACK: '已回退' }
export const fmt = (v) => (v ? new Date(v).toLocaleString('zh-CN', { hour12: false }) : '—')
export const options = (s) => (s ? String(s).split(',') : [])
export const can = (member) => !!member?.enabled && ['OWNER', 'MANAGER', 'DEVELOPER'].includes(member.role)
