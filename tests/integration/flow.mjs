// V3 需求 → 设计评审 → 拆解任务 → 执行 → 测试 → 归档 全流程，含失败用例。只在隔离演示库运行。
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
// 0 管理员(项目经理) 1 林开发 2 陈测试 3 吴开发(组长) 4 王产品 5 李运维 6 刘浩(测试)
const [pm, dev, qa, lead, po, ops, qa2] = await Promise.all(users.slice(0, 7).map(login))
const root = '/projects/' + p
const day = (n, h = 18) => {
  const d = new Date(Date.now() + n * 86400000)
  d.setHours(h, 0, 0, 0)
  return d.toISOString()
}
const status = async (c, id) => (await c.call('/tasks/' + id)).status
const msg = (e) => String(e?.message || e)

// ---------- 角色与限制开关 ----------
const teams = (await pm.call(root + '/teams')).teams
const people = await pm.call(root + '/people')
const member = (c) => people.find((x) => x.user_id === String(c.user.id))
let me = await pm.call(root + '/me')
await dev.call(root + '/members/' + member(lead).member_id + '/roles', { revision: me.settings.permission_revision, roles: ['LEAD'], teamIds: [teams[0].id] }, 'PUT', 403)
await pm.call(root + '/members/' + member(lead).member_id + '/roles', { revision: me.settings.permission_revision, roles: ['LEAD'] }, 'PUT', 422)
await pm.call(root + '/members/' + member(lead).member_id + '/roles', { revision: me.settings.permission_revision, roles: ['GUEST', 'DEV'] }, 'PUT', 422)
await pm.call(root + '/members/' + member(pm).member_id + '/roles', { revision: me.settings.permission_revision, roles: ['DEV'] }, 'PUT', 422)
await pm.call(root + '/members/' + member(lead).member_id + '/roles', { revision: me.settings.permission_revision, roles: ['LEAD', 'DEV'], teamIds: [teams[0].id] }, 'PUT')
await pm.call(root + '/members/' + member(lead).member_id + '/roles', { revision: me.settings.permission_revision, roles: ['LEAD'], teamIds: [teams[0].id] }, 'PUT', 409)
me = await pm.call(root + '/me')
await pm.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: true }, 'PUT')
assert.deepEqual((await lead.call(root + '/me')).roles, ['LEAD', 'DEV'])
const devMe = await dev.call(root + '/me')
assert.equal(devMe.restricted, true)
assert.equal(devMe.home, 'my')
assert(!devMe.menus.includes('requirements') && !devMe.menus.includes('overview'))
console.log('角色分配、开关、乐观锁 OK')

// ---------- 需求：创建、设计、打回、评审通过 ----------
const reqBody = {
  name: '订单导出 V3',
  sprintId: sid,
  ownerId: po.user.id,
  reviewerId: pm.user.id,
  designDue: day(3),
  dueTime: day(10),
  priority: 'MAJOR',
  source: '客户沟通',
  description: '财务需要按筛选条件导出订单'
}
assert(me.menus.indexOf('sprints') < me.menus.indexOf('requirements'))
const reviewPath = root + '/design-review'
const before = (await pm.call(root + '/me')).settings
assert(!before.design_review_enabled)
const switchReview = { revision: before.permission_revision, enabled: true }
await dev.call(reviewPath, switchReview, 'PUT', 403)
const simple = await po.call(root + '/requirements', { name: '免评审设计', sprintId: sid, ownerId: po.user.id })
assert(!simple.actions.reviewEnabled && !simple.design_due && !simple.reviewer_id)
const archived = await po.call('/requirements/' + simple.id + '/design/submit', { revision: simple.revision, content: '直接归档' })
assert.equal(archived.status, 'DESIGNED')
assert(!archived.designs[0].reviewer_id)
await pm.call(reviewPath, switchReview, 'PUT')
await pm.call(reviewPath, switchReview, 'PUT', 409)
await po.call(root + '/requirements', { name: '缺少评审信息', sprintId: sid, ownerId: po.user.id }, 'POST', 422)
const refs = root + '/github/repository-references'
const reference = { repository: 'https://github.com/Org/Example.git' }
await dev.call(refs, reference, 'POST', 403)
await pm.call(refs, { repository: 'https://github.com/Org/Bad?token=test' }, 'POST', 422)
await pm.call(refs, reference)
assert.deepEqual(await pm.call(refs), ['org/example'])
assert(!(await dev.call(root + '/help-scope')).codeRepositories.includes('org/example'))
assert(!(await pm.call(root + '/github/repositories')).some(r => r.repo === 'org/example'))
await pm.call(refs + '?repository=org%2Fexample', undefined, 'DELETE')
assert.deepEqual(await pm.call(refs), [])
await dev.call(root + '/requirements', reqBody, 'POST', 403)
await po.call(root + '/requirements', { ...reqBody, ownerId: dev.user.id }, 'POST', 422)
await po.call(root + '/requirements', { ...reqBody, designDue: day(11) }, 'POST', 422)
await po.call(root + '/requirements', { ...reqBody, sprintId: null }, 'POST', 422)
let req = await po.call(root + '/requirements', reqBody)
const rid = req.id
assert.equal(typeof rid, 'string')
assert.equal(req.status, 'DESIGNING')
await dev.call(root + '/requirements', undefined, 'GET', 403)
await dev.call('/requirements/' + rid, undefined, 'GET', 403)
await lead.call('/requirements/' + rid, undefined, 'GET', 403)
assert.deepEqual((await lead.call(root + '/requirements')).map(r => r.id), [simple.id])
await pm.call('/requirements/' + rid + '/design', { revision: req.revision, content: '<p>草稿</p>' }, 'PUT', 403)
req = await po.call('/requirements/' + rid + '/design', { revision: req.revision, content: '<p>第一版草稿</p>' }, 'PUT')
await po.call('/requirements/' + rid + '/design/submit', { revision: req.revision - 1, content: '<p>x</p>' }, 'POST', 409)
await po.call('/requirements/' + rid + '/design/submit', { revision: req.revision, content: '<p> </p>' }, 'POST', 422)
req = await po.call('/requirements/' + rid + '/design/submit', { revision: req.revision, content: '<p>导出字段：订单号、金额、时间</p>' })
assert.equal(req.status, 'REVIEWING')
await po.call('/requirements/' + rid + '/design/approve', { revision: req.revision }, 'POST', 403)
await pm.call('/requirements/' + rid + '/design/reject', { revision: req.revision, note: '太短' }, 'POST', 422)
req = await pm.call('/requirements/' + rid + '/design/reject', { revision: req.revision, note: '请补充导出权限说明' })
assert.equal(req.status, 'DESIGNING')
assert.equal(req.designs[0].state, 'REJECTED')
await po.call('/requirements/' + rid + '/design/submit', { revision: req.revision, content: '<p>v2</p>' }, 'POST', 422)
req = await po.call('/requirements/' + rid + '/design/submit', { revision: req.revision, content: '<p>导出字段与权限：仅财务角色</p>', changeNote: '补充导出权限' })
req = await pm.call('/requirements/' + rid + '/design/approve', { revision: req.revision, note: '可以拆解' })
assert.equal(req.status, 'DESIGNED')
assert.equal(req.design_version, 2)
assert.deepEqual(new Set((await lead.call(root + '/requirements')).map(r => r.id)), new Set([simple.id, rid]))
const leadView = await lead.call('/requirements/' + rid)
assert(leadView.designs.every((x) => x.state === 'APPROVED'))
const pmNotes = await po.call('/notifications?projectId=' + p)
assert(pmNotes.items.some((x) => x.event_code === 'N03'))
assert(pmNotes.items.some((x) => x.event_code === 'N04'))
console.log('需求设计、打回、评审归档 OK')

// ---------- 拆解任务（整批原子） ----------
const row = (name, owner, more = {}) => ({ name, ownerId: owner.user.id, dueTime: day(5), criteria: '导出结果与筛选一致', ...more })
await dev.call('/requirements/' + rid + '/tasks/batch', { tasks: [row('越权拆解', dev)] }, 'POST', 403)
const bad = await po.call('/requirements/' + rid + '/tasks/batch', { tasks: [row('导出接口', dev), row('', ops)] }, 'POST', 422).catch((e) => e)
assert.match(JSON.stringify(bad), /第 2 行/)
assert.equal((await pm.call('/requirements/' + rid)).tasks.length, 0, '失败的批次不应部分创建')
await po.call('/requirements/' + rid + '/tasks/batch', { tasks: [row('导出接口', dev, { collaboratorIds: [dev.user.id] })] }, 'POST', 422)
req = await po.call('/requirements/' + rid + '/tasks/batch', {
  tasks: [row('导出接口', dev, { collaboratorIds: [lead.user.id], plannedStart: day(0, 9) }), row('导出按钮', ops)]
})
assert.equal(req.status, 'IN_PROGRESS')
assert.equal(req.tasks.length, 2)
const [taskA, taskB] = req.tasks.map((t) => t.id)
console.log('拆解任务 OK')

// 讨论引用始终按读取人权限解析，反查不能绕过需求权限
const forum = root + '/discussions'
const ref = {kind:'REQ', id:rid}
const topic = {title:'接口协作', category:'技术方案',body:'联调顺序',refs:[ref,{kind:'TASK',id:taskA}], mentions:[dev.user.id]}
await dev.call(forum, topic, 'POST',422)
await pm.call(forum,{...topic,refs:[{kind:'TASK',id:sid}]},'POST',422)
const discussion = forum + '/' + (await pm.call(forum,topic)).id
const hidden = (await dev.call(discussion)).posts[0]
assert(hidden.refs.some(r=>r.restricted && !r.id && !r.label))
assert(!JSON.stringify(hidden).includes(String(rid)))
assert((await pm.call(discussion)).posts[0].refs.some(r=>r.id===rid))
assert((await dev.call(root+'/discussions?kind=TASK&target='+taskA)).length===1)
await dev.call(forum+'?kind=REQ&target='+rid,undefined,'GET',403)
assert((await dev.call('/notifications?projectId='+p)).items.some(x=>x.event_code==='N17'))
await dev.call(discussion+'/posts',{body:'可以联调'})
const thread = await pm.call(discussion)
const change = {revision:thread.revision,postId:thread.posts[1].id,action:'accept'}
await dev.call(discussion+'/manage',change,'POST',403)
await pm.call(discussion+'/manage',change)
await pm.call(discussion+'/manage',change,'POST',409)
assert.equal((await dev.call(discussion)).accepted_id,change.postId)
await pm.call(discussion+'/manage',{...change,action:'delete',revision:thread.revision+1,reason:'示例'})
const removed = await dev.call(discussion)
assert.equal(removed.accepted_id,null)
assert.equal(removed.posts[1].body,null)
assert(!JSON.stringify(removed).includes('可以联调'))
console.log('引用权限、提醒、反向关联、采纳、删评、并发 OK')

// ---------- 执行：进展、用例、确认完成 ----------
let t = await dev.call('/tasks/' + taskA)
assert.equal(t.status, 'TODO')
assert.equal(t.actions.complete, undefined)
await qa.call('/tasks/' + taskA + '/start', { revision: t.revision }, 'POST', 403)
await dev.call('/tasks/' + taskA + '/complete', { revision: t.revision, summary: 'x' }, 'POST', 422)
t = await dev.call('/tasks/' + taskA + '/progress', { content: '开始联调导出接口' })
assert.equal(t.status, 'DEV')
assert.equal(t.actions.complete, '请先创建测试用例')
await dev.call('/tasks/' + taskA + '/complete', { revision: t.revision, summary: '完成' }, 'POST', 422)
await dev.call('/tasks/' + taskA + '/remind-cases', {})
const prior = (await lead.call(root + '/my-work')).progressCount
const withdrawn = await lead.call('/tasks/' + taskA + '/progress', { content: '协助人补充说明', outputs:[{url:'https://example.org/withdraw'}] })
const tl = await dev.call('/tasks/' + taskA + '/timeline')
const pid2 = tl.find((x) => x.kind === 'PROGRESS' && x.content === '协助人补充说明').id
await dev.call('/progress/' + pid2 + '/withdraw', {}, 'POST', 403)
assert.equal((await lead.call(root + '/my-work')).progressCount,prior+1)
await lead.call('/progress/' + pid2 + '/withdraw', {})
assert.equal((await lead.call(root + '/my-work')).progressCount,prior)
assert(!(await lead.call(root + '/my-work/progress')).some(o=>o.id===pid2))
assert(!(await dev.call(root+'/outputs')).some(o=>o.url==='https://example.org/withdraw'))
const beforeDelivery = await pm.call(root + '/output-summary')
assert(beforeDelivery.tasks.some(row => row.id === String(taskA)))
assert(!beforeDelivery.outputs.some(row => row.issue_id === String(taskA)))
assert(!JSON.stringify(beforeDelivery).includes('requirement_name'))
assert((await dev.call('/tasks/' + taskA + '/timeline')).some((x) => x.id === pid2 && x.withdrawn))
await qa.call('/tasks/' + taskA + '/progress', { content: '测试人员不能提交进展' }, 'POST', 403)
await qa.call('/tasks/' + taskA + '/progress', { kind: 'COMMENT', content: '测试人员可以评论' })
const caseBody = { name: '按状态筛选后导出', steps: ['筛选已支付', '点击导出'], expected: '只包含已支付订单', importance: 'CORE' }
await dev.call('/tasks/' + taskA + '/cases', caseBody, 'POST', 403)
await po.call('/tasks/' + taskA + '/cases', { ...caseBody, steps: [] }, 'POST', 422)
let cases = await po.call('/tasks/' + taskA + '/cases', caseBody)
cases = await po.call('/tasks/' + taskA + '/cases', { ...caseBody, name: '空结果导出', importance: 'NORMAL' })
assert.equal(cases.length, 2)
t = await dev.call('/tasks/' + taskA)
assert.equal(t.actions.complete, '')
await dev.call('/tasks/' + taskA + '/blockers', { reason: '等待财务确认字段' })
t = await dev.call('/tasks/' + taskA)
assert.equal(t.actions.complete, '请先解除阻塞')
await dev.call('/tasks/' + taskA + '/complete', { revision: t.revision, summary: '完成', auto: true }, 'POST', 422)
t = await dev.call('/tasks/' + taskA + '/blockers/' + t.blockers[0].id + '/resolve', { resolution: '财务已确认' })

await dev.call('/tasks/' + taskA + '/complete', { revision: t.revision, summary: '完成', testerId: ops.user.id }, 'POST', 422)
const output = {url:'https://github.com/example/team/commit/abcd1234',title:'导出代码'}
const progressUrl = '/tasks/'+taskA+'/progress'
await dev.call(progressUrl,{content:'无效',outputs:[{url:'javascript:alert(1)'}]},'POST',422)
await dev.call(progressUrl,{kind:'COMMENT',content:'无效',outputs:[output]},'POST',422)
t=await lead.call(progressUrl,{content:'协助开发',outputs:[output]})
const evidence=t.outputs[0]
assert.equal(evidence.kind,'COMMIT')
assert.equal(evidence.author_id,String(lead.user.id))
await dev.call(progressUrl,{content:'重复',outputs:[output]},'POST',422)
await dev.call('/tasks/'+taskA+'/complete',{revision:t.revision,summary:'无效',outputIds:[taskB]},'POST',422)
const options = await dev.call('/tasks/' + taskA + '/tester-options')
assert(options.autoAvailable)
assert(options.options.some((o) => o.participant && o.user_id === String(dev.user.id)))
assert.notEqual(options.auto.user_id, String(dev.user.id))
t = await dev.call('/tasks/' + taskA + '/complete', { revision: t.revision, summary: '导出接口完成，已自测', outputIds:[evidence.id], links: ['https://git.example/mr/1'], auto: true })
assert.deepEqual(t.current_round.links,[output.url,'https://git.example/mr/1'])
assert.equal(t.current_round.outputs[0].author_id,String(lead.user.id))
assert.equal((await pm.call(root+'/outputs')).filter(x=>x.id===evidence.id).length,1)
await lead.call('/progress/'+evidence.progress_id+'/withdraw',{},'POST',422)
console.log('成果归属、复用与快照保护 OK')
assert.equal(t.status, 'WAIT_TEST')
assert.equal(t.test_round, 1)
const tester = [qa, qa2].find((c) => String(c.user.id) === t.tester_id)
const other = tester === qa ? qa2 : qa
assert(tester, '自动分配应选择测试角色成员')
console.log('进展、撤回、阻塞、用例、确认完成（自动分配）OK')

// ---------- 测试：不通过 → 回到执行 ----------
await other.call('/tasks/' + taskA + '/test/start', { revision: t.revision }, 'POST', 403)
t = await tester.call('/tasks/' + taskA + '/test/start', { revision: t.revision })
assert.equal(t.status, 'TESTING')
const snap = t.current_round.case_snapshot
assert.equal(snap.length, 2)
await tester.call('/tasks/' + taskA + '/test/results', { revision: t.revision, results: [{ caseId: snap[0].id, result: 'FAIL' }] }, 'PUT', 422)
t = await tester.call('/tasks/' + taskA + '/test/results', { revision: t.revision, results: [{ caseId: snap[0].id, result: 'FAIL', actual: '包含了未支付订单' }] }, 'PUT')
await tester.call('/tasks/' + taskA + '/test/conclude', { revision: t.revision }, 'POST', 422)
cases = await tester.call('/tasks/' + taskA + '/cases', { ...caseBody, name: '测试补充：大数据量导出' })
assert(cases.some((c) => c.added_in_test))
t = await dev.call('/tasks/' + taskA)
assert.equal(t.current_round.case_snapshot.length, 3)
const all = t.current_round.case_snapshot.map((c, i) => ({ caseId: c.id, result: i === 0 ? 'FAIL' : 'PASS', actual: i === 0 ? '包含了未支付订单' : undefined }))
t = await tester.call('/tasks/' + taskA + '/test/conclude', { revision: t.revision, results: all })
assert.equal(t.status, 'DEV')
assert((await dev.call('/notifications?projectId=' + p)).items.some((x) => x.event_code === 'N09'))
const mine = await dev.call(root + '/my-work')
assert(mine.tasks.find((x) => x.id === taskA).returned)
console.log('测试不通过退回执行 OK')

// ---------- 第二轮：通过 → 待归档 → 驳回 → 第三轮 → 归档 ----------
t = await dev.call('/tasks/' + taskA + '/complete', { revision: t.revision, summary: '修复筛选条件', testerId: tester.user.id, outputs:[{url:'https://github.com/example/team/pull/2'}] })
assert.equal(t.current_round.outputs[0].kind,'PR')
const report = await pm.call(root + '/output-summary')
const history = report.rounds.filter(r => r.issue_id === String(taskA))
assert.equal(history.length, 2)
assert.equal(history[1].conclusion, 'FAIL')
assert.equal(history[0].output_ids, t.current_round.outputs[0].id)
assert.equal(report.executions.find(e => e.round_id === history[1].id).executed, 3)
assert(!JSON.stringify(report).includes('包含了未支付订单'))
const feed = await ops.call(root + '/output-feed')
assert(feed.reports.some(r => r.id === history[1].id && r.author_id && r.executed === 3))
assert(!JSON.stringify(feed).includes('requirement_name'))
const firstRound = (await pm.call('/tasks/'+taskA+'/rounds')).find(r=>r.round_no===1)
assert.deepEqual(firstRound.links,[output.url,'https://git.example/mr/1'])
assert.equal(firstRound.outputs[0].author_id,String(lead.user.id))
t = await tester.call('/tasks/' + taskA + '/test/start', { revision: t.revision })
const pass = (round) => round.case_snapshot.map((c) => ({ caseId: c.id, result: 'PASS' }))
t = await tester.call('/tasks/' + taskA + '/test/conclude', { revision: t.revision, results: pass(t.current_round) })
assert.equal(t.status, 'WAIT_ARCHIVE')
await po.call('/tasks/' + taskA + '/archive', { revision: t.revision }, 'POST', 403)
await pm.call('/tasks/' + taskA + '/reject', { revision: t.revision }, 'POST', 422)
t = await pm.call('/tasks/' + taskA + '/reject', { revision: t.revision, reason: '缺少导出审计日志' })
assert.equal(t.status, 'DEV')
t = await dev.call('/tasks/' + taskA + '/complete', { revision: t.revision, summary: '补充审计日志', auto: true })
const third = [qa, qa2].find((c) => String(c.user.id) === t.tester_id)
await pm.call('/tasks/' + taskA + '/tester', { revision: t.revision, testerId: third === qa ? qa2.user.id : qa.user.id }, 'POST', 422)
t = await pm.call('/tasks/' + taskA + '/tester', { revision: t.revision, testerId: third === qa ? qa2.user.id : qa.user.id, reason: '原测试人请假' })
const finalTester = third === qa ? qa2 : qa
t = await finalTester.call('/tasks/' + taskA + '/test/start', { revision: t.revision })
t = await finalTester.call('/tasks/' + taskA + '/test/conclude', { revision: t.revision, results: pass(t.current_round) })
t = await pm.call('/tasks/' + taskA + '/archive', { revision: t.revision, note: '按期交付' })
assert.equal(t.status, 'ARCHIVED')
const ownCompleted = (await dev.call(root + '/my-work')).completed.find(row=>row.id === String(taskA))
assert(ownCompleted)
const ownNotes = (await dev.call(root + '/my-work/progress')).filter(row=>row.issue_id === String(taskA))
assert.equal(ownCompleted.progress_count,ownNotes.length)
assert(!ownNotes.some(row=>row.content === '协助开发'))
assert.equal((await pm.call('/tasks/' + taskA + '/rounds')).length, 3)
console.log('驳回、改派测试人、归档 OK')

// ---------- 取消、需求自动完成、重新打开 ----------
let tb = await ops.call('/tasks/' + taskB)
await lead.call('/tasks/' + taskB + '/cancel', { revision: tb.revision, reason: '合并到导出接口' }, 'POST', 403)
await ops.call('/tasks/' + taskB + '/cancel', { revision: tb.revision, reason: '合并到导出接口' }, 'POST', 403)
tb = await pm.call('/tasks/' + taskB + '/cancel', { revision: tb.revision, reason: '合并到导出接口' })
assert.equal(tb.status, 'CANCELLED')
req = await pm.call('/requirements/' + rid)
assert.equal(req.status, 'DONE')
assert((await po.call('/notifications?projectId=' + p)).items.some((x) => x.event_code === 'N11'))
t = await pm.call('/tasks/' + taskA + '/reopen', { revision: t.revision, reason: '客户追加字段' })
assert.equal((await pm.call('/requirements/' + rid)).status, 'IN_PROGRESS')
await pm.call('/tasks/' + taskA + '/start', { revision: t.revision - 1 }, 'POST', 409)
console.log('取消、需求自动完成、重新打开 OK')

// ---------- 需求变更：设计新版本，任务标记需核对 ----------
req = await pm.call('/requirements/' + rid)
req = await po.call('/requirements/' + rid + '/change', { revision: req.revision, reason: '增加导出字段：优惠金额' })
assert.equal(req.status, 'DESIGNING')
req = await po.call('/requirements/' + rid + '/design/submit', { revision: req.revision, content: '<p>导出字段增加优惠金额</p>', changeNote: '增加优惠金额' })
req = await pm.call('/requirements/' + rid + '/design/approve', { revision: req.revision })
assert.equal(req.design_version, 3)
assert.equal(req.status, 'IN_PROGRESS')
t = await dev.call('/tasks/' + taskA)
assert.equal(t.design_changed_from, 2)
t = await dev.call('/tasks/' + taskA + '/design-checked', { revision: t.revision })
assert.equal(t.design_changed_from, null)
console.log('需求变更与设计核对 OK')

// ---------- 内部安排与组长权限 ----------
const internal = { name: '测试环境部署', sprintId: sid, ownerId: lead.user.id, teamId: teams[0].id, dueTime: day(2), description: '部署导出服务', criteria: '可访问' }
await dev.call(root + '/tasks', internal, 'POST', 403)
await lead.call(root + '/tasks', { ...internal, teamId: teams[1].id }, 'POST', 403)
await lead.call(root + '/tasks', { ...internal, description: '' }, 'POST', 422)
await lead.call(root + '/tasks', { ...internal, plannedStart: day(3) }, 'POST', 422)
await lead.call(root + '/tasks', { ...internal, milestones: [{ name: '节点', plannedDate: day(9).slice(0, 10) }] }, 'POST', 422)
let it = await lead.call(root + '/tasks', { ...internal, milestones: [{ name: '环境就绪', plannedDate: day(1).slice(0, 10) }], cases: [caseBody] })
assert.equal(it.internal, true)
assert.equal(it.case_count, 1)
await lead.call('/tasks/' + it.id, { ...internal, revision: it.revision, dueTime: day(4) }, 'PUT', 422)
it = await lead.call('/tasks/' + it.id, { ...internal, revision: it.revision, dueTime: day(4), reason: '等待机器', milestones: it.milestones.map((m) => ({ id: m.id, name: m.name, plannedDate: m.planned_date })) }, 'PUT')
assert(it.delay_days >= 1)
assert((await lead.call('/tasks/' + it.id + '/timeline')).some((x) => x.kind === 'CHANGE' && x.field === 'due_time'))
console.log('内部安排、组长范围、截止调整 OK')

// ---------- 看板、总览、时间轴、我的任务 ----------
const board = await dev.call(root + '/board')
assert.equal(board.sprintId, String(sid))
assert(!board.tasks.some((x) => x.status === 'CANCELLED'))
await dev.call(root + '/overview', undefined, 'GET', 403)
const ov = await pm.call(root + '/overview')
assert(ov.metrics.sprintTotal >= 2)
assert.equal(ov.week.length, 7)
const gantt = await lead.call(root + '/timeline')
assert(gantt.tasks.some((x) => x.id === it.id && x.nodes.length === 1))
assert((await finalTester.call(root + '/my-work')).tasks.every((x) => x.buckets.length))
assert.equal((await dev.call(root + '/tasks?flag=noCase')).tasks.length, 0)
console.log('看板、总览、时间轴、我的任务 OK')

// ---------- 旧接口 ----------
await pm.call('/issues', { projectId: p, type: 'TASK', name: '旧接口', sprint: { id: sid } }, 'POST', 422)
await pm.call('/issues/' + taskA + '/plan', {}, 'POST', 410)
await pm.call(root + '/work-queue?mode=mine', undefined, 'GET', 410)
await pm.call('/issues/' + taskA, undefined, 'DELETE', 422)
console.log('旧接口已停用 OK')

// ---------- 关闭角色限制：正式成员拥有业务权限，流程规则仍然有效 ----------
me = await pm.call(root + '/me')
await dev.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: false }, 'PUT', 403)
await pm.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: false }, 'PUT')
assert((await dev.call(root + '/me')).menus.includes('requirements'))
await dev.call(root + '/requirements')
const open = await dev.call(root + '/tasks', { ...internal, ownerId: dev.user.id, teamId: teams[1].id })
await dev.call('/tasks/' + open.id + '/complete', { revision: open.revision, summary: 'x', auto: true }, 'POST', 422)
await dev.call(root + '/members/' + member(qa).member_id + '/roles', { revision: (await dev.call(root + '/me')).settings.permission_revision, roles: ['PM'] }, 'PUT', 403)
console.log('角色限制关闭：成员可操作，成员管理仍限项目经理 OK')
me = await pm.call(root + '/me')
await pm.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: true }, 'PUT')
fs.writeFileSync('.local/v3.json', JSON.stringify({ rid, taskA, taskB, internal: it.id }), { mode: 0o600 })
