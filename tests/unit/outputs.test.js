import { describe, it, expect } from 'vitest'
import { safeUrl, githubKind, evidenceStatus, selectedOutputs } from '../../gogoscrum-web-client/src/v3/outputs.js'

describe('任务成果', () => {
  it('识别提交、PR 和仓库', () => {
    expect(githubKind('https://github.com/m/a/commit/fdefe35')).toBe('COMMIT')
    expect(githubKind('https://github.com/m/a/pull/1/files')).toBe('PR')
    expect(githubKind('https://github.com/m/a')).toBe('REPO')
    expect(githubKind('https://github.com.example.org/m/a')).toBe('')
  })
  it('旧记录只给安全的网页地址提供跳转', () => {
    for (const s of [
      'javascript:void(0)',
      'data:text/html,example',
      '//example.org',
      'https://a:b@example.org',
      '旧版文字'
    ])
      expect(safeUrl(s)).toBe('')
    expect(safeUrl('https://example.org/a')).toBe('https://example.org/a')
  })
  it('忽略没有填写的行，并区分阶段与提测结果', () => {
    expect(
      selectedOutputs([
        { title: '', url: ' ' },
        { title: '待补全', url: '' }
      ])
    ).toHaveLength(1)
    expect(evidenceStatus({})).toBe('未选入测试')
    expect(evidenceStatus({ round_no: 1, conclusion: 'FAIL' })).toBe('测试未通过')
  })
})
