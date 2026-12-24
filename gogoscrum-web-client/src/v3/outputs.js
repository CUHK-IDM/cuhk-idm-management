export const kinds = {
  COMMIT: 'GitHub 提交',
  PR: 'GitHub PR',
  REPO: 'GitHub 仓库',
  DEMO: '演示地址',
  DESIGN: '设计稿',
  DOC: '文档',
  OTHER: '其他链接',
  LEGACY: '历史记录'
}
export function safeUrl(value) {
  try {
    const u = new URL(value)
    return /^https?:$/.test(u.protocol) && !u.username && !u.password ? u.href : ''
  } catch {
    return ''
  }
}
export function githubKind(value) {
  if (!safeUrl(value)) return ''
  const u = new URL(value)
  if (u.hostname !== 'github.com') return ''
  const path = u.pathname
  if (/^\/[^/]+\/[^/]+\/commit\/[a-f0-9]{7,40}\/?$/i.test(path)) return 'COMMIT'
  if (/^\/[^/]+\/[^/]+\/pull\/\d+(\/.*)?$/.test(path)) return 'PR'
  if (/^\/[^/]+\/[^/]+\/?$/.test(path)) return 'REPO'
  return ''
}
export const evidenceStatus = (x) =>
  !x.round_no ? '未选入测试' : x.conclusion === 'PASS' ? '测试通过' : x.conclusion === 'FAIL' ? '测试未通过' : '待验证'
export const selectedOutputs = (list) => list.filter((o) => o.url.trim() || o.title.trim())
