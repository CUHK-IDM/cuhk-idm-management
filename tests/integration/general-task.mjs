// 事务任务不依赖迭代和需求，不产生测试记录。隔离项目内同时验证旧客户端兼容性。
import fs from 'node:fs'
import assert from 'node:assert/strict'
import { client } from './client.mjs'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const accounts = JSON.parse(fs.readFileSync('.local/accounts.json'))
const { pid, sid } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const project = '/projects/' + pid
const login = async i => {
  const c = client()
  await c.login(accounts[i].username, accounts[i].password)
  return c.call
}
const [pm, owner, other] = await Promise.all([0, 4, 2].map(login))
const person = await owner(project + '/me')
const input = { name: '准备客户交流会资料', taskMode: 'GENERAL', ownerId: person.userId }
const create = project + '/tasks'
await pm(create, { ...input, taskMode: 'DEVELOPMENT', sprintId: sid, dueTime: new Date(), description:'方案', criteria:'按时完成' }, 'POST', 422)
const example = { name: '校验', steps: ['打开'], expected: '正确显示', importance: 'CORE' }
for (const extra of [{ cases: [example] }, { testerId: person.userId }, { requirementId: '1' }, { sprintId: '1' }, { taskMode: 'INVALID' }])
  await pm(create, { ...input, ...extra }, 'POST', 422)
const direct = await pm(create, input)
assert.equal(direct.actions.finish, '')
assert.equal(direct.actions.editCases, undefined)
assert.equal(direct.actions.remindCases, undefined)
assert.equal(direct.sprint_id, null)
const path = '/tasks/' + direct.id
const rev = { revision: direct.revision }
if (person.restricted) await other(path + '/finish', rev, 'POST', 403)
await pm(path + '/cases', example, 'POST', 403)
await pm(path + '/cases/copy', { fromTaskId: direct.id }, 'POST', 403)
await pm(path + '/remind-cases', {}, 'POST', 422)
await pm(path + '/complete', rev, 'POST', 422)
await pm(path, { ...input, ...rev, taskMode: 'DEVELOPMENT' }, 'PUT', 422)
assert(!(await pm(project + '/case-targets')).some(t => t.id === direct.id))
assert(!(await pm(project + '/tasks?flag=noCase')).tasks.some(t => t.id === direct.id))
const done = await owner(path + '/finish', rev)
assert.equal(done.status, 'ARCHIVED')
assert.equal(done.status_name, '已完成')
assert.equal(done.test_round, 0)
assert.equal(done.current_round, null)
assert((await owner(project + '/my-work')).completed.some(t => t.id === direct.id))
await owner(path + '/finish', rev, 'POST', 409)
const t = await pm(create, { ...input, sprintId:sid, name: '整理活动反馈', description: '归集各渠道反馈' })
assert.equal(t.sprint_id, sid)
const more = '/tasks/' + t.id
const edited = await pm(more, { ...input, sprintId:sid, revision:t.revision, name:t.name, description:t.description, dueTime:new Date(Date.now()+86400000) }, 'PUT')
assert.equal(edited.sprint_id,sid)
assert.equal(edited.task_mode, 'GENERAL')
assert(edited.due_time)
await pm(more, { ...input, revision:edited.revision, testerId:person.userId }, 'PUT', 422)
const work = await owner(more + '/progress', { content: '已收齐第一批' })
assert.equal(work.status, 'DEV')
const card = (await owner(project + '/board?sprintId=' + sid)).tasks.find(x => x.id === t.id)
assert.equal(card.description_preview, '归集各渠道反馈')
assert.equal(card.progress_preview, '已收齐第一批')
assert.equal(card.can_finish, true)
await owner(more + '/finish', { revision: work.revision })
const overview = await pm(project + '/overview')
assert.equal(overview.activity.find(event => event.issue_id === t.id).content, '完成事务任务')
assert(overview.metrics.generalDone >= 2)
const dev = (await other(project + '/me')).userId
const legacy = await pm(create, { name: '保留测试链路', ownerId: dev, sprintId: sid, dueTime: new Date(Date.now()+86400000), description: '兼容验证', criteria: '验证通过', cases: [example] })
assert.equal(legacy.task_mode, 'DEVELOPMENT')
assert.equal(legacy.actions.finish, undefined)
await pm('/tasks/' + legacy.id + '/finish', { revision: legacy.revision }, 'POST', 422)
console.log('事务创建、直接完成、进展、权限、用例隔离及开发任务防绕过 OK')
