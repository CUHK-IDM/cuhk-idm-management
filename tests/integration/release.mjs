// V3 发布范围：需求完成后才能纳入版本、任务须通过所属需求选择、核心用例在最近一轮全部通过、按角色限制发布操作。
import fs from 'node:fs'
import assert from 'node:assert/strict'
import { client } from './client.mjs'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated', '请使用 scripts/test-fresh.sh 在隔离库中运行')
const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
const { pid: p, sid } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const login = async (u) => {
  const c = client()
  c.user = await c.login(u.username, u.password)
  return c
}
// 0 管理员(项目经理) 1 林开发 2 陈测试 3 吴开发 4 王产品 5 李运维 6 刘浩(测试)
const [pm, dev, qa, , po, , qa2] = await Promise.all(users.slice(0, 7).map(login))
const root = '/projects/' + p
const day = (n) => new Date(Date.now() + n * 86400000).toISOString()
let me = await pm.call(root + '/me')
if (!me.restricted) await pm.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: true }, 'PUT')

// 准备：自评审需求 → 拆解 → 执行 → 测试通过 → 归档 → 需求完成
let req = await pm.call(root + '/requirements', { name: '发布范围检查需求', sprintId: sid, ownerId: pm.user.id, reviewerId: pm.user.id, designDue: day(1), description: '发布检查' })
req = await pm.call('/requirements/' + req.id + '/design/submit', { revision: req.revision, content: '<p>自评审设计</p>' })
assert.equal(req.status, 'DESIGNED', '负责人即评审人时提交即归档')
req = await pm.call('/requirements/' + req.id + '/tasks/batch', { tasks: [{ name: '发布检查任务', ownerId: dev.user.id, dueTime: day(3), criteria: '核心用例通过' }] })
const taskId = req.tasks[0].id
await pm.call('/tasks/' + taskId + '/cases', { name: '核心流程', steps: ['执行'], expected: '成功', importance: 'CORE' })
await pm.call('/tasks/' + taskId + '/cases', { name: '一般流程', steps: ['执行'], expected: '成功', importance: 'NORMAL' })

const release = { versionNo: 'V3.0.' + Date.now().toString().slice(-4), name: 'V3 发布范围检查', ownerId: pm.user.id }
await dev.call(root + '/releases', release, 'POST', 403)
let v = await pm.call(root + '/releases', release)
let checks = await pm.call('/releases/' + v.id + '/checks')
assert.equal(checks['实际交付工作项全部完成'], false, '空范围不能发布')
assert.equal(checks['核心用例在最近一轮测试中全部通过'], false)
assert(!('已关联有效测试报告' in checks), '旧版测试报告不再是发布门槛')
await pm.call('/releases/' + v.id + '/issues', { revision: v.revision, ids: [req.id] }, 'POST', 422) // 需求未完成
await pm.call('/releases/' + v.id + '/issues', { revision: v.revision, ids: [taskId] }, 'POST', 422) // 任务未完成

let t = await dev.call('/tasks/' + taskId + '/progress', { content: '完成' })
t = await dev.call('/tasks/' + taskId + '/complete', { revision: t.revision, summary: '完成', auto: true })
const tester = [qa, qa2].find((c) => String(c.user.id) === t.tester_id)
t = await tester.call('/tasks/' + taskId + '/test/start', { revision: t.revision })
t = await tester.call('/tasks/' + taskId + '/test/conclude', { revision: t.revision, results: t.current_round.case_snapshot.map((c) => ({ caseId: c.id, result: 'PASS' })) })
t = await pm.call('/tasks/' + taskId + '/archive', { revision: t.revision })
assert.equal((await pm.call('/requirements/' + req.id)).status, 'DONE')
console.log('发布准备：需求完成 OK')

v = await pm.call('/releases/' + v.id)
await pm.call('/releases/' + v.id + '/issues', { revision: v.revision, ids: [taskId] }, 'POST', 422) // 需通过所属需求选择
await dev.call('/releases/' + v.id + '/issues', { revision: v.revision, ids: [req.id] }, 'POST', 403)
await pm.call('/releases/' + v.id + '/issues', { revision: v.revision, ids: [req.id] })
v = await pm.call('/releases/' + v.id)
assert.equal(v.issues.length, 2, '选择需求会带入其全部任务')
checks = await pm.call('/releases/' + v.id + '/checks')
assert.equal(checks['实际交付工作项全部完成'], true)
assert.equal(checks['核心用例在最近一轮测试中全部通过'], true)
console.log('发布范围与测试证据检查 OK')

await dev.call('/releases/' + v.id + '/approve', { revision: v.revision }, 'POST', 403)
await pm.call('/releases/' + v.id + '/ready', { revision: v.revision }, 'POST', 422) // 未确认范围、未填构建
v = await pm.call('/releases/' + v.id + '/approve', { revision: v.revision })
v = await pm.call('/releases/' + v.id, { ...release, buildNo: 'build-42', rollbackPlan: '回滚镜像并验证导出', revision: v.revision }, 'PUT')
checks = await pm.call('/releases/' + v.id + '/checks')
assert(Object.values(checks).every(Boolean), JSON.stringify(checks))
v = await pm.call('/releases/' + v.id + '/ready', { revision: v.revision })
v = await pm.call('/releases/' + v.id + '/publish', { revision: v.revision, note: '生产环境部署完成' })
assert.equal(v.state, 'PUBLISHED')
await pm.call('/releases/' + v.id, { ...release, revision: v.revision }, 'PUT', 422)
// 已发布版本的任务重新打开后，不影响已冻结的快照
console.log('确认范围、可发布、登记上线 OK')

// 关闭按角色限制后，正式成员可以管理发布
me = await pm.call(root + '/me')
await pm.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: false }, 'PUT')
const draft = await dev.call(root + '/releases', { ...release, versionNo: release.versionNo + '-b', ownerId: dev.user.id })
assert(draft.id)
me = await pm.call(root + '/me')
await pm.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: true }, 'PUT')
await dev.call('/releases/' + draft.id, { ...release, versionNo: release.versionNo + '-c', ownerId: dev.user.id, revision: draft.revision }, 'PUT', 403)
await po.call('/releases/' + draft.id, { ...release, versionNo: release.versionNo + '-c', ownerId: dev.user.id, revision: draft.revision }, 'PUT')
console.log('发布权限随角色限制开关 OK')
