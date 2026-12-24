import { expect, it } from 'vitest'
import { githubAccountError } from '../../gogoscrum-web-client/src/v3/githubAccount.js'

it('接受用户名、@账号和个人主页', () => {
  for (const value of ['user-1', ' @user1 ', 'https://github.com/User-1/', 'x'.repeat(39)])
    expect(githubAccountError(value)).toBe('')
})

it('阻止错误格式并返回对应原因', () => {
  for (const value of [
    '',
    '   ',
    '@',
    '@@a',
    'u@host.test',
    '-u',
    'u-',
    'u--n',
    'a_b',
    '中文',
    'user name',
    'a'.repeat(40),
    'https://github.com/a/repo',
    'https://github.com/a?tab=repositories',
    'https://other.org/a',
    'github.com/abc',
    'https://github.com/@user'
  ])
    expect(githubAccountError(value)).not.toBe('')
  expect(githubAccountError('a@b.com')).toContain('邮箱')
  expect(githubAccountError('https://github.com/a/repo')).toContain('仓库')
})
