// V3 权限矩阵：按角色限制开启 / 关闭两种模式，以及并发修改。只在隔离演示库运行。
import assert from 'node:assert/strict'
import fs from 'node:fs'
import { client } from './client.mjs'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const { pid, sid } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
const login = async (u) => {
  const c = client()
  c.user = await c.login(u.username, u.password)
  return c
}
// 0 项目经理 1 开发 2 测试 3 组长 4 产品经理 … 19 访客
const [pm, dev, qa, lead, po] = await Promise.all(users.slice(0, 5).map(login))
const guestUser = users.at(-2)
const guest = await login(guestUser)
const root = '/projects/' + pid
const teams = (await pm.call(root + '/teams')).teams
const people = await pm.call(root + '/people')
const mid = (u) => people.find((x) => x.user_id === String(u.id)).member_id
const rev = async () => (await pm.call(root + '/me')).settings.permission_revision
await pm.call(root + '/members/' + mid(guestUser) + '/roles', { revision: await rev(), roles: ['GUEST'] }, 'PUT')
const due = new Date(Date.now() + 4 * 86400000).toISOString()
const task = (teamId, ownerId, name = '权限矩阵任务') => ({ name, sprintId: sid, teamId, ownerId, dueTime: due, description: '权限回归', criteria: '按角色校验' })
const requirement = (ownerId) => ({ name: '权限矩阵需求', sprintId: sid, ownerId, reviewerId: pm.user.id, designDue: due })
async function setRestricted(enabled) {
  await pm.call(root + '/role-restriction', { revision: await rev(), enabled }, 'PUT')
  assert.equal((await dev.call(root + '/me')).restricted, enabled)
}

// ---------- 开启按角色限制 ----------
await setRestricted(true)
const expect = async (c, path, body, method, status) => c.call(path, body, method, status)
// 组长与产品经理不具有知识库代编权，开关关闭后规则不变。
const article = await dev.call('/docs', { projectId:pid,name:'成员知识权限',content:'只读验证' })
const articlePath = '/docs/' + article.id
async function checkAuthor() {
  for (const c of [lead,po,qa,guest]) {
    await expect(c,articlePath,{...article, name:'不允许代编'},'POST',403)
    await expect(c,articlePath,undefined,'DELETE',403)
  }
}
await checkAuthor()
// 需求
await expect(dev, root + '/requirements', undefined, 'GET', 403)
await expect(qa, root + '/requirements', undefined, 'GET', 403)
await expect(guest, root + '/requirements', undefined, 'GET', 403)
await lead.call(root + '/requirements')
await expect(lead, root + '/requirements', requirement(po.user.id), 'POST', 403)
await expect(dev, root + '/requirements', requirement(po.user.id), 'POST', 403)
const r = await po.call(root + '/requirements', requirement(po.user.id))
// 任务创建：项目经理；组长限所管小组；产品经理限自己的需求；开发、测试、访客不能创建
const own = await lead.call(root + '/tasks', task(teams[0].id, lead.user.id, '组长本组任务'))
await expect(lead, root + '/tasks', task(teams[1].id, dev.user.id), 'POST', 403)
await expect(po, root + '/tasks', task(teams[1].id, dev.user.id), 'POST', 403)
await expect(dev, root + '/tasks', task(teams[1].id, dev.user.id), 'POST', 403)
await expect(qa, root + '/tasks', task(teams[1].id, dev.user.id), 'POST', 403)
await expect(guest, root + '/tasks', task(teams[1].id, dev.user.id), 'POST', 403)
const pmTask = await pm.call(root + '/tasks', task(teams[1].id, dev.user.id, '项目经理指派任务'))
// 负责人须为开发、测试、组长或项目经理
await expect(pm, root + '/tasks', task(teams[1].id, po.user.id), 'POST', 422)
// 执行：只有参与者；评论：正式成员；访客只读
await expect(qa, '/tasks/' + pmTask.id + '/start', { revision: pmTask.revision }, 'POST', 403)
await expect(lead, '/tasks/' + pmTask.id + '/start', { revision: pmTask.revision }, 'POST', 403)
await qa.call('/tasks/' + pmTask.id + '/progress', { kind: 'COMMENT', content: '测试评论' })
await expect(guest, '/tasks/' + pmTask.id + '/progress', { kind: 'COMMENT', content: '访客评论' }, 'POST', 403)
await guest.call('/tasks/' + pmTask.id)
await guest.call('/tasks/' + pmTask.id + '/timeline')
assert.deepEqual((await guest.call('/tasks/' + pmTask.id)).actions, {})
// 编辑：项目经理；组长限本组；创建者
await expect(dev, '/tasks/' + pmTask.id, { revision: pmTask.revision, name: '越权修改' }, 'PUT', 403)
await expect(lead, '/tasks/' + pmTask.id, { revision: pmTask.revision, name: '越权修改' }, 'PUT', 403)
// 并发：同一修订号只有一个成功
const results = await Promise.allSettled([
  dev.call('/tasks/' + pmTask.id + '/start', { revision: pmTask.revision }),
  pm.call('/tasks/' + pmTask.id + '/start', { revision: pmTask.revision })
])
assert.equal(results.filter((x) => x.status === 'fulfilled').length, 1, JSON.stringify(results.map((x) => x.reason?.message)))
assert.match(results.find((x) => x.status === 'rejected').reason.message, / 409 /)
// 取消：项目经理、组长（本组）
await expect(lead, '/tasks/' + pmTask.id + '/cancel', { revision: (await pm.call('/tasks/' + pmTask.id)).revision, reason: '越权取消' }, 'POST', 403)
const ownNow = await lead.call('/tasks/' + own.id + '/cancel', { revision: own.revision, reason: '计划调整' })
assert.equal(ownNow.status, 'CANCELLED')
// 总览、时间轴：项目经理、产品经理、组长
await expect(dev, root + '/overview', undefined, 'GET', 403)
await expect(dev, root + '/timeline', undefined, 'GET', 403)
await lead.call(root + '/overview')
await po.call(root + '/timeline')
// 菜单
const menus = async (c) => (await c.call(root + '/me')).menus
assert.deepEqual(await menus(guest), ['board', 'tasks', 'cases', 'discussions', 'knowledge'])
for (const path of ['/outputs', '/output-feed', '/output-feed/reports/1', '/output-summary', '/github/commits']) {
  await expect(guest, root + path, undefined, 'GET', 403)
}
await expect(dev, root + '/output-summary', undefined, 'GET', 403)
assert(Array.isArray((await dev.call(root + '/output-feed')).reports))
assert(!(await menus(dev)).includes('outputs'))
assert(!(await menus(pm)).includes('outputs'))
await expect(guest, root + '/my-work/progress', undefined, 'GET', 403)
assert((await menus(dev)).includes('cases'))
assert.deepEqual(await guest.call(root+'/case-targets'),[])
assert((await dev.call(root+'/cases')).every(row=>!('requirement_name' in row)))
await expect(dev,root+'/cases?requirementId=INTERNAL',undefined,'GET',403)
assert((await menus(dev)).includes('sprints'))
assert(!(await menus(pm)).includes('releases'))
assert((await menus(pm)).includes('settings'))
// 迭代计划只有项目经理维护
await expect(lead, '/sprints', { name: '越权迭代', project: { id: pid }, startDate: Date.now(), endDate: Date.now() + 86400000 }, 'POST', 403)
// 成员与开关只有项目经理
await expect(lead, root + '/members/' + mid(dev.user) + '/roles', { revision: await rev(), roles: ['PM'] }, 'PUT', 403)
await expect(lead, root + '/role-restriction', { revision: await rev(), enabled: false }, 'PUT', 403)
console.log('按角色限制：需求、任务、执行、编辑、取消、总览、菜单、迭代、成员管理 OK')

// ---------- 关闭按角色限制 ----------
await setRestricted(false)
await checkAuthor()
await dev.call(articlePath,undefined,'DELETE')
// 关闭角色限制也不能获得关联仓库的权限，非法地址不得触发外部请求。
const github = root + '/github'
assert.deepEqual(await pm.call(github + '/repositories'), [])
assert.deepEqual(await dev.call(github + '/commits'), {})
await dev.call(github + '/repositories', undefined, 'GET', 403)
await dev.call(github + '/repositories', {repository:'team/demo'}, 'POST', 403)
await lead.call(github + '/repositories/1/retry', {}, 'POST', 403)
await guest.call(github + '/repositories/1', undefined, 'DELETE', 403)
await pm.call(github + '/repositories', {repository:'https://github.com.example.org/a/b'}, 'POST', 422)
const discussions=root+'/discussions'
const subject={category:'问答',title:'访客只读',body:'检查权限'}
await guest.call(discussions,subject,'POST',403)
const topicPath=discussions+'/'+(await dev.call(discussions,subject)).id
await qa.call(topicPath+'/posts',{body:'检查回复'})
const post=(await guest.call(topicPath)).posts[1]
await dev.call(topicPath+'/manage',{action:'delete',revision:1,postId:post.id,reason:'检查'},'POST',403)
await pm.call(topicPath+'/manage',{action:'close',revision:1})
await dev.call(topicPath+'/posts',{body:'已关闭'},'POST',422)
await dev.call(root + '/requirements')
const free = await dev.call(root + '/requirements', requirement(qa.user.id))
assert.equal(free.status, 'DESIGNING')
const freeTask = await qa.call(root + '/tasks', task(teams[1].id, po.user.id, '关闭限制后的任务'))
await dev.call('/tasks/' + freeTask.id + '/progress', { content: '非参与者也可以提交进展' })
await expect(guest, root + '/tasks', task(teams[1].id, dev.user.id), 'POST', 403)
await expect(guest, root + '/requirements', undefined, 'GET', 403)
await expect(dev, root + '/members/' + mid(qa.user) + '/roles', { revision: await rev(), roles: ['PM'] }, 'PUT', 403)
await expect(dev, root + '/role-restriction', { revision: await rev(), enabled: true }, 'PUT', 403)
// 流程规则仍然有效：没有用例不能确认完成
const ft = await dev.call('/tasks/' + freeTask.id)
await expect(dev, '/tasks/' + freeTask.id + '/complete', { revision: ft.revision, summary: '完成', auto: true }, 'POST', 422)
assert.equal(ft.actions.complete, '请先创建测试用例')
console.log('关闭限制：正式成员拥有业务权限，访客只读，成员管理仍限项目经理，流程规则不变 OK')
await setRestricted(true)
await pm.call(root + '/members/' + mid(guestUser) + '/roles', { revision: await rev(), roles: ['DEV'] }, 'PUT')
void r
