// V3 显示工具：常量与规则见 rules.js，这里补充日期格式化。
import dayjs from 'dayjs'
export * from './rules.js'

export const iso = (v) => (v ? dayjs(v).toISOString() : null)
export const day = (v) => (v ? dayjs(v).format('M月D日') : '—')
export const time = (v) => (v ? dayjs(v).format('M月D日 HH:mm') : '—')
export const full = (v) => (v ? dayjs(v).format('YYYY-MM-DD HH:mm') : '—')
export const ymd = (v) => (v ? dayjs(v).format('YYYY-MM-DD') : null)
export function ago(v) {
  if (!v) return ''
  const m = dayjs().diff(dayjs(v), 'minute')
  if (m < 1) return '刚刚'
  if (m < 60) return m + ' 分钟前'
  if (m < 1440) return Math.floor(m / 60) + ' 小时前'
  if (m < 2880) return '昨天 ' + dayjs(v).format('HH:mm')
  return time(v)
}

/** 带类型前缀的编号：需求显示 R-N，任务显示 T-N，原始格式 PROJ-N 不变 */
export function codeLabel(code, type) {
  if (!code) return ''
  const dash = code.lastIndexOf('-')
  if (dash < 0) return code
  const proj = code.slice(0, dash)
  const num = code.slice(dash + 1)
  const prefix = type === 'REQUIREMENT' ? 'R' : 'T'
  return proj + '-' + prefix + num
}
