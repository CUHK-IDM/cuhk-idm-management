import { client } from '../integration/client.mjs'
import { randomBytes } from 'node:crypto'
import fs from 'node:fs'
import assert from 'node:assert/strict'
if (process.env.DELIVERY_FIXTURE !== 'isolated') throw Error('仅在隔离演示库中生成，请使用 scripts/test-fresh.sh')
const c = client(),
  admin = 'deliveryadmin',
  initial = process.env.BOOTSTRAP_PASSWORD
let identity = await c.login(admin, initial)
assert(identity.mustChangePassword)
await c.call('/projects', undefined, 'GET', 403)
const password = randomBytes(15).toString('hex')
await c.call('/users/my/pwd', { oldPassword: initial, newPassword: password }, 'PUT')
await c.call('/projects', undefined, 'GET', 401)
identity = await c.login(admin, password)
assert(!identity.mustChangePassword)
assert.equal(await c.call('/settings/signup'), false)
await c.call('/settings', { allowSignup: true }, 'PUT', 412)
await c.call('/users/register', { username: 'blocked_signup', nickname: '注册检查' }, 'POST', 412)
let p = await c.call('/projects', { name: '订单管理系统', code: 'OMS', description: '演示环境 · 订单导出与财务核对' })
let current = await c.call('/projects/' + p.id)
assert.deepEqual(
  current.issueGroups.map((g) => g.stage),
  ['TODO', 'DEV', 'TEST', 'DONE']
)
for (const option of ['testing','member-api']) {
  const root = '/projects/' + p.id
  const state = await c.call(root + '/me')
  assert.equal(Boolean(state.settings[option === 'testing' ? 'testing_enabled' : 'member_api_enabled']), false)
  await c.call(root + '/workflow/' + option, {enabled:true,revision:state.settings.permission_revision},'PUT')
}
const t = await c.call('/projects/' + p.id + '/teams')
assert.equal(t.teams.length, 3)
assert.equal(t.categories.length, 7)
const people = [
  '林开发',
  '陈测试',
  '吴开发',
  '王产品',
  '李运维',
  '刘浩',
  '何怡',
  '方平',
  '苏晨',
  '杨帆',
  '高洋',
  '赵安',
  '唐林',
  '李雯',
  '黄兴',
  '徐敏',
  '朱旭',
  '马涛',
  '许默'
]
// V3 角色：0 林开发 开发、1 陈测试 测试、2 吴开发 开发（之后设为组长）、3 王产品 产品经理、4 李运维 开发、5 刘浩 测试
const roleOf = [['DEV'], ['TEST'], ['DEV'], ['PRODUCT'], ['DEV'], ['TEST']]
let rows = people.map((nickname, i) => ({
  username: 'member' + String(i + 2).padStart(2, '0'),
  nickname,
  team: t.teams[[1, 2, 0, 2, 2][i] ?? i % 2].name,
  roles: roleOf[i] ?? ['DEV']
}))
let created = await c.call('/users/batch', { projectId: p.id, rows })
const accounts = [{ id: identity.id, username: admin, password }]
for (const u of created) {
  const member = client()
  const loggedIn = await member.login(u.username, u.password)
  assert(loggedIn.mustChangePassword)
  const newPassword = randomBytes(15).toString('hex')
  await member.call('/users/my/pwd', { oldPassword: u.password, newPassword }, 'PUT')
  accounts.push({ ...u, password: newPassword })
}
await c.call('/teams/' + t.teams[2].id + '/members', { userId: identity.id, main: true })
const s = await c.call('/sprints', {
  name: 'Sprint 001',
  goal: '财务人员独立导出订单数据',
  startDate: Date.now() - 86400000,
  endDate: Date.now() + 12 * 86400000,
  project: { id: p.id }
})
const me = await c.call('/projects/' + p.id + '/me')
assert.deepEqual(me.roles, ['PM'])
assert.equal(me.home, 'overview')
fs.writeFileSync('.local/baseline.json', JSON.stringify({ pid: p.id, sid: s.id }), { mode: 0o600 })
fs.writeFileSync('.local/accounts.json', JSON.stringify(accounts), { mode: 0o600 })
console.log('Fresh project, 4 stages, 7 categories, 3 teams, 20 credentials and first login OK')
const extra = await c.call('/users/batch', { rows: [{ username: 'outsider', nickname: '独立访客' }] })
const outsider = client()
await outsider.login('outsider', extra[0].password)
let second = randomBytes(12).toString('hex')
await outsider.call('/users/my/pwd', { oldPassword: extra[0].password, newPassword: second }, 'PUT')
await outsider.call('/logout', {})
await outsider.login('outsider', second)
for (const path of [
  '/projects/' + p.id + '/teams',
  '/projects/' + p.id + '/catalog',
  '/projects/' + p.id + '/releases',
  '/projects/' + p.id + '/knowledge',
  '/projects/' + p.id + '/knowledge/links',
  '/projects/' + p.id + '/requirements',
  '/projects/' + p.id + '/my-work',
  '/projects/' + p.id + '/board',
  '/projects/' + p.id + '/tasks',
  '/projects/' + p.id + '/overview',
  '/projects/' + p.id + '/me',
  '/projects/' + p.id + '/discussions',
  '/projects/' + p.id + '/outputs',
  '/projects/' + p.id + '/output-summary',
  '/projects/' + p.id + '/case-targets',
  '/projects/' + p.id + '/metrics'
]) {
  await outsider.call(path, undefined, 'GET', 403)
}
await outsider.call('/projects/' + p.id + '/knowledge/links', {name:'外部',url:'https://example.org/'}, 'POST', 403)
await outsider.call('/projects/' + p.id + '/tasks', { name: '外部请求', sprintId: s.id }, 'POST', 403)
await outsider.call('/projects/' + p.id + '/requirements', { name: '外部请求', sprintId: s.id }, 'POST', 403)
await c.call('/users/' + extra[0].id + '/enabled', undefined, 'DELETE')
await outsider.call('/projects', undefined, 'GET', 401)
console.log('Nonmember isolation + revoked sessions OK')
