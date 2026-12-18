// Run against the local, disposable sample project only.
import fs from 'node:fs'
import { client } from './client.mjs'
import assert from 'node:assert/strict'
const credentials = JSON.parse(fs.readFileSync('.local/accounts.json'))
const { pid: p, sid: s } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const clients = await Promise.all(
  credentials.slice(0, 6).map(async (u) => {
    let c = client()
    c.user = await c.login(u.username, u.password)
    return c
  })
)
const [admin, rev, qa, dev, po, ops] = clients
const a = admin.call,
  root = '/projects/' + p
const groups = (await a(root)).issueGroups,
  team = (await a(root + '/teams')).teams[0].id
const run = Date.now().toString().slice(-7)
const path = '.local/flow.json'
let data = fs.existsSync(path) ? JSON.parse(fs.readFileSync(path)) : { ver: 'V1.0.0', run }
function remember(k, obj) {
  data[k] = obj
  fs.writeFileSync(path, JSON.stringify(data))
  return obj
}
const make = (name, type = 'TASK', more = {}) => ({
  projectId: p,
  sprint: { id: s },
  type,
  name,
  teamId: team,
  owner: { id: dev.user.id },
  acceptorId: po.user.id,
  priority: 'MAJOR',
  criteria: '按业务时区筛选已支付订单，笔数及金额与后台结果一致',
  ...more
})
const item = (id) => a('/issues/' + id)
async function act(c, id, key, body, expected) {
  return c.call('/issues/' + id + '/' + key, { ...body, revision: (await item(id)).revision }, 'POST', expected)
}
async function move(id, stage, expected) {
  const g = groups.find((g) => g.stage === stage)
  return dev.call('/issues/' + id + '/move/' + g.id + '?revision=' + (await item(id)).revision, {}, 'POST', expected)
}
if (!data.v)
  remember(
    'v',
    (
      await ops.call(root + '/releases', {
        versionNo: data.ver,
        name: '订单导出 · 发布回退演练',
        ownerId: ops.user.id,
        issues: [],
        reports: []
      })
    ).id
  )
const url = '/releases/' + data.v
if (!data.tc) {
  const tc = await qa.call('/testing/cases', {
    projectId: p,
    coreCase: true,
    details: {
      name: '导出金额和后台金额核对',
      type: 'ACCEPTANCE',
      priority: 'CRITICAL',
      steps: [{ description: '导出当日已支付订单', expectation: '导出金额与后台一致' }]
    }
  })
  assert(tc.coreCase)
  remember('tc', tc)
}
if (!data.plan) {
  const plan = await qa.call('/testing/plans', {
    projectId: p,
    name: '订单导出与金额核对',
    type: 'REGRESSION',
    owner: { id: qa.user.id },
    sprintId: s,
    releaseId: data.v,
    startDate: Date.now() - 10000,
    endDate: Date.now() + 86400000
  })
  await qa.call('/testing/plans/' + plan.id + '/cases', [data.tc.id])
  remember('plan', plan.id)
}
async function execute(status, id, override, expected) {
  const issueRound = id ? (await a('/issues/' + id + '/delivery')).issue_delivery[0].round_no : undefined
  const result = status === 'SUCCESS' ? '笔数和金额核对一致' : '金额多计一次退款'
  return qa.call(
    '/testing/runs',
    {
      issueId: id,
      issueRound: override ?? issueRound,
      projectId: p,
      testCaseId: data.tc.id,
      testCaseDetailsId: data.tc.details.id,
      testCaseVersion: 1,
      testPlanId: data.plan,
      status,
      result,
      stepResults: [{ status, result }]
    },
    'POST',
    expected
  )
}
// Starting unassigned work claims it without team membership.
const groupFree = make('无组成员领取', 'TASK', { owner: null, teamId: null, priority: 'CRITICAL' })
const claim = await dev.call('/issues', groupFree)
const devGroups =
  (await dev.call(root + '/teams')).members.find((m) => m.user_id === dev.user.id).teams?.split(',') || []
for (const id of devGroups) await dev.call('/teams/' + id + '/members/' + dev.user.id, undefined, 'DELETE')
await move(claim.id, 'DEV')
const owned = await item(claim.id)
assert.equal(owned.owner.id, dev.user.id)
assert(!owned.teamId)
await rev.call('/issues/' + claim.id + '/move/' + groups[1].id + '?revision=' + claim.revision, {}, 'POST', 409)
for (const id of devGroups)
  await dev.call('/teams/' + id + '/members', { userId: dev.user.id, main: id === devGroups[0] })
await act(dev, claim.id, 'blockers', {
  note: '等待输入',
  passed: false,
  helperId: qa.user.id,
  untilAt: '2026-12-22T20:00:00'
})
assert((await a('/sprints/' + s)).issues.find((i) => i.id === claim.id).blocked)
await act(dev, claim.id, 'blockers', { note: '已收到', passed: true })
assert(!(await a('/sprints/' + s)).issues.find((i) => i.id === claim.id).blocked)
assert.equal((await a('/issues/' + claim.id + '/delivery')).issue_blocker[0].resolution, '已收到')
assert.deepEqual(await a(root+'/label-conflicts'),[])
const req = await po.call('/issues', { name: '财务按日期导出已支付订单', projectId: p, type: 'REQUIREMENT' })
assert.equal(req.requirementStatus, 'UNPLANNED')
assert.equal((await a(root + '/requirements?status=UNPLANNED&source=内部需求&keyword=已支付')).length, 1)
const plan = { sprintId: s, acceptorId: po.user.id, criteria: '导出订单', tasks: [] }
await act(po, req.id, 'plan', plan, 422)
plan.tasks = ['接口', '导出', '回归'].map((name) => ({ name, ownerId: dev.user.id }))
const planned = await act(dev, req.id, 'plan', plan)
assert.equal(planned.items.length, 3)
assert(!(await a('/sprints/' + s)).issues.some((i) => i.type === 'REQUIREMENT'))
assert.equal((await dev.call(root + '/work-queue?mode=mine')).filter((x) => x.requirement_id === req.id).length, 3)
remember('req', planned.items[0].id)
const evidence = {
  note: '已核对空结果、权限及金额',
  codeChange: true,
  artifact: 'OMS / 示例合并请求 #23',
  checksPassed: true
}
async function toTest(id) {
  if ((await item(id)).issueGroup.stage === 'TODO') {
    await move(id, 'DONE', 422)
    await move(id, 'DEV')
  }
  if ((await item(id)).issueGroup.stage === 'DEV') {
    await move(id, 'TEST', 422)
    await act(dev, id, 'delivery', { note: '缺少分类' }, 422)
    await act(dev, id, 'delivery', { ...evidence, checksPassed: false }, 422)
    await act(dev, id, 'delivery', evidence)
    assert.equal((await item(id)).issueGroup.stage, 'TEST')
  }
}
async function complete(id) {
  if ((await item(id)).issueGroup.stage === 'DONE') return
  await toTest(id)
  const log = await a('/issues/' + id + '/delivery')
  const voted = (k) => log.issue_acceptance.some((x) => x.kind === k && x.round_no == log.issue_delivery[0].round_no)
  if (!voted('QA')) {
    await move(id, 'DONE', 422)
    if (id === data.bug) {
      const unrelated = await execute('SUCCESS')
      await act(qa, id, 'acceptances', { kind: 'QA', passed: true, runId: unrelated.id, note: '非任务记录' }, 422)
      await execute('SUCCESS', id, 999, 422)
      await toTest(data.req)
      const other = await execute('SUCCESS', data.req)
      await act(qa, id, 'acceptances', { kind: 'QA', passed: true, runId: other.id, note: '不可挪用其他卡片记录' }, 422)
      const stale = await execute('SUCCESS', id)
      await execute('FAILED', id)
      await act(qa, id, 'acceptances', { kind: 'QA', passed: true, runId: stale.id, note: '旧记录不可验收' }, 422)
    }
    const test = await execute('SUCCESS', id)
    assert.equal(test.issueId, id)
    assert.equal((await a('/issues/' + id + '/delivery')).runs[0].id, test.id)
    await act(qa, id, 'acceptances', { kind: 'QA', passed: true, runId: test.id, note: '回归通过' })
  }
  assert.equal((await item(id)).issueGroup.stage, 'DONE')
}
if (!data.failure) {
  await toTest(data.req)
  await execute('FAILED', data.req)
  await act(dev, data.req, 'reviews', { note: '旧接口' }, 422)
  await act(dev, data.req, 'acceptances', { kind: 'QA', passed: true, note: '可跨岗位验收，但不能跳过执行证据' }, 422)
  await act(qa, data.req, 'acceptances', { kind: 'QA', passed: true, note: '缺少记录' }, 422)
  await act(dev, data.req, 'acceptances', { kind: 'QA', passed: false, note: '退款重复计算，退回修复' })
  assert.equal((await item(data.req)).issueGroup.stage, 'DEV')
  remember('failure', true)
}
if (!data.bug) {
  const bug = await qa.call(
    '/issues',
    make('修复退款金额重复计算', 'BUG', {
      severity: 'BLOCKER',
      affectedVersion: 'V1.0.0-rc1',
      testPlan: { id: data.plan },
      testCase: { id: data.tc.id },
      bugDetails: '测试环境，筛选含退款的订单后导出，金额多计一次退款。'
    })
  )
  await qa.call('/issues/' + data.req + '/links/' + bug.id, {})
  remember('bug', bug.id)
}
await complete(data.bug)
await complete(data.req)
for (const child of planned.items.slice(1)) await complete(child.id)
assert.equal((await item(req.id)).requirementStatus, 'PENDING')
assert.equal((await po.call(root + '/work-queue?mode=accept')).length, 1)
await act(po, req.id, 'requirement-acceptance', { passed: false, note: '返工', returnedIds: [data.req] })
assert.equal((await item(req.id)).requirementStatus, 'ACTIVE')
assert.equal((await item(planned.items[1].id)).issueGroup.stage, 'DONE')
await toTest(data.req)
const previous = (await a('/issues/' + data.req + '/delivery')).issue_acceptance.find((x) => x.passed).run_id
await act(qa, data.req, 'acceptances', { kind: 'QA', passed: true, runId: previous, note: '前一轮的通过记录' }, 422)
await complete(data.req)
console.log('rejected unrelated tests, stale rounds and cross-card approvals')
await act(qa, req.id, 'requirement-acceptance', { passed: true, note: '通过' })
assert.equal((await item(req.id)).requirementStatus, 'ACCEPTED')
const independent = await a('/issues', make('部署资料'))
await move(independent.id, 'DEV')
await act(qa, independent.id, 'delivery', { note: '人工核对', codeChange: false })
await act(qa, independent.id, 'acceptances', { kind: 'QA', passed: true, note: '正确' })
assert.equal((await item(independent.id)).issueGroup.stage, 'DONE')

await dev.call('/issues/' + data.req + '/owner/' + rev.user.id, {}, 'POST', 422)
await dev.call('/issues/' + data.req + '/move/' + groups[1].id + '?revision=0', {}, 'POST', 409)
console.log('stale evidence and owner reassignment guarded')
console.log('split, partial return, QA rejection, bug, re-test, product acceptance: OK')
await new Promise((r) => setTimeout(r, 900))
if (!data.report) {
  const preview = await qa.call('/testing/reports/preview/' + data.plan)
  const report = await qa.call('/testing/reports', { ...preview, name: 'V1.0.0 核心业务回归报告' })
  remember('report', report.id)
}
let v = await a(url)
async function action(c, key, note, expected) {
  let value = await c.call(url + '/' + key, { revision: v.revision, note }, 'POST', expected)
  if (!expected) v = value
}
if (v.state === 'PLANNED') {
  v = await ops.call(
    url,
    {
      versionNo: data.ver,
      name: '订单导出 · 发布回退演练',
      ownerId: ops.user.id,
      buildNo: 'OMS-2026.12',
      notes: '订单日期筛选和金额修复',
      risks: '仅演示环境',
      rollbackPlan: '切回前一构建，核对金额与订单笔数',
      issues: [req.id, data.req, data.bug],
      reports: [data.report],
      revision: v.revision
    },
    'PUT'
  )
  assert.equal(v.issues.length, 5)
  assert((await a('/sprints/' + s)).issues.find((i) => i.id === data.req).releaseIds.includes(v.id))
  assert((await a('/issues/' + req.id + '/children')).versions.some((i) => i.id === v.id))
  assert.deepEqual(v.reruns, [])
  await ops.call(url + '/issues', { revision: v.revision, ids: [data.req] }, 'POST', 422)
  await action(ops, 'ready', '缺验收', 422)
  await action(po, 'approve', '确认交付清单')
  await ops.call(url + '/issues', { revision: v.revision, ids: [req.id, data.bug, independent.id] }, 'POST')
  v = await a(url)
  assert(!v.approved_by)
  await action(ops, 'ready', '范围已改变', 422)
  await action(dev, 'approve', '确认更新后的交付清单')
  const approved = v.approved_by
  const update = {
    versionNo: v.version_no,
    name: v.name,
    ownerId: v.owner_id,
    buildNo: v.build_no,
    rollbackPlan: v.rollback_plan,
    risks: v.risks,
    notes: '修订发布说明',
    issues: [independent.id, data.bug, req.id],
    reports: [data.report]
  }
  v = await ops.call(url, { ...update, revision: v.revision }, 'PUT')
  assert.equal(v.approved_by, approved)
  console.log(v.checks)
  await action(dev, 'ready', '构建已确认')
  v = await ops.call(url, { ...update, name: '更新显示名称', revision: v.revision }, 'PUT')
  assert.equal(v.state, 'READY')
  v = await ops.call(url, { ...update, buildNo: 'build-2', revision: v.revision }, 'PUT')
  assert.equal(v.state, 'PLANNED')
  assert.equal(v.approved_by, approved)
  await action(dev, 'ready', '构建已复核')
}
if (v.state === 'READY') await action(qa, 'publish', '演示环境模拟上线，无实际对外部署')
if (v.state === 'PUBLISHED') {
  await action(ops, 'verify', '演练发现性能异常')
  await action(ops, 'rollback', '回退演练，复核原版本数据一致')
}
assert.equal(v.state, 'ROLLED_BACK')
assert(v.snapshot)
const snapshot = v.snapshot
await act(po, req.id, 'plan', {
  sprintId: s,
  acceptorId: dev.user.id,
  criteria: '不应覆盖',
  tasks: [{ name: '新增范围' }]
})
assert.equal((await item(req.id)).criteria, plan.criteria)
assert.equal((await item(req.id)).acceptorId, plan.acceptorId)
assert.equal((await item(req.id)).requirementStatus, 'ACTIVE')
assert.deepEqual((await a(url)).snapshot, snapshot)
console.log('release checks, scope invalidation, snapshot, verification, rollback: OK')
console.log(await a(root + '/metrics'))
