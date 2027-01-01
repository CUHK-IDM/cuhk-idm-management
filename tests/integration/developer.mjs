import fs from 'node:fs'
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { client } from './client.mjs'
import { designExample } from '../../docs/developer-api/design-example.mjs'

assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
const { pid: p, sid } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const pm = client(),
  dev = client()
const manager = await pm.login(users[0].username, users[0].password)
const developer = await dev.login(users[1].username, users[1].password)
const base = '/developer/v1',
  tokens = base + '/personal-tokens',
  project = '/projects/' + p
const date = (ms) => new Date(Date.now() + ms).toISOString()
const me = await pm.call(project + '/me')
if (!me.restricted)
  await pm.call(project + '/role-restriction', { revision: me.settings.permission_revision, enabled: true }, 'PUT')
const options = await dev.call(tokens + '/options')
assert(!options.find((x) => x.id === p).scopes.includes('design:write'))
const make = (scopes) => ({ name: '接口联调', projectIds: [p], expiresAt: date(3600000), scopes })
const all = make([
  'design:write',
  'requirements:read',
  'tasks:read',
  'tasks:create',
  'progress:write',
  'files:write',
  'files:read'
])
await dev.call(tokens, all, 'POST', 403)
const a = await pm.call(tokens, all)
const limited = make(['tasks:read', 'progress:write', 'files:write'])
const b = await dev.call(tokens, limited)
assert(!JSON.stringify(await pm.call(tokens)).includes(a.accessToken))
async function api(t, path, method = 'GET', data, status = 200, key = randomUUID()) {
  const multi = data instanceof FormData
  const res = await fetch((process.env.DELIVERY_HOST || 'http://127.0.0.1:18080') + base + path, {
    method,
    headers: {
      ...(t ? { Authorization: 'Bearer ' + t.accessToken } : {}),
      'Idempotency-Key': key,
      ...(multi ? {} : { 'Content-Type': 'application/json' })
    },
    body: multi ? data : JSON.stringify(data)
  })
  const raw = await res.text()
  assert.equal(res.status, status, path + ' ' + (res.status >= 400 ? raw.slice(0, 320) : res.status))
  return JSON.parse(raw)
}
await api(null, '/me', 'GET', undefined, 401)
assert.equal((await api(a, '/me')).userId, String(manager.id))
await api(b, '/projects/1/tasks/TEST-1', 'GET', undefined, 403)
await dev.call(tokens + '/' + a.tokenId, undefined, 'DELETE', 403)
const req = await pm.call(project + '/requirements', {
  name: '令牌回归',
  ownerId: manager.id,
  reviewerId: manager.id,
  sprintId: sid,
  designDue: date(86400000),
  description: '测试只读边界'
})
const root = project + '/requirements/' + req.code
if (process.env.DELIVERY_HOST === 'http://127.0.0.1:18090') {
  const example = await pm.call(project + '/requirements', {
    name: '手册示例', ownerId: manager.id, reviewerId: manager.id, sprintId: sid, designDue: date(86400000)
  })
  const params = { base: process.env.DELIVERY_HOST + base, token: a.accessToken, projectId: p, code: example.code }
  assert.equal((await designExample(params)).status, 'DESIGNING')
  assert.equal((await designExample({ ...params, content: '示例设计' })).result, 'DRAFT_SAVED')
  await assert.rejects(designExample({ ...params, content: '覆盖' }), /已有草稿/)
}
await api(b, root + '?view=design', 'GET', undefined, 403)
const context = await api(a, root + '?view=design')
assert(context.actions.includes('saveDraft'))
async function upload(token, path, name, text) {
  const f = new FormData()
  f.set('file', new Blob([text]), name)
  return (await api(token, path + '/files', 'POST', f)).fileId
}
const fid = await upload(a, root, 'notes.txt', '回归中文附件')
const body = { content: '<img src=x>\n已录入设计', revision: context.revision, appendFileIds: [fid] }
const key = randomUUID()
const saved = await api(a, root + '/design/draft', 'PUT', body, 200, key)
assert.equal(saved.status, 'DESIGNING')
assert.deepEqual(await api(a, root + '/design/draft', 'PUT', body, 200, key), saved)
await api(a, root + '/design/draft', 'PUT', { ...body, content: '不同输入' }, 409, key)
await api(a, root + '/design/draft', 'PUT', { revision: saved.revision, content: '覆盖' }, 409)
const next = await api(a, root + '/design/draft', 'PUT', {
  revision: saved.revision,
  content: '设计第二稿',
  replaceExisting: true
})
const excerpt = await api(a, root + '/attachments/' + fid + '/text?revision=' + next.revision)
assert.equal(excerpt.chunks[0].text, '回归中文附件')
const approved = await pm.call('/requirements/' + req.id + '/design/submit', {
  content: '设计通过',
  fileIds: [fid],
  revision: next.revision
})
assert.equal(approved.status, 'DESIGNED')
const managerGuide = (await pm.call(project + '/help-scope')).developer
assert(managerGuide.some((x) => x.id === 'design') && managerGuide.some((x) => x.id === 'plan'))
assert(!(await dev.call(project + '/help-scope')).developer.some((x) => ['design', 'plan'].includes(x.id)))
const plan = await api(a, root + '?view=planning')
const row = {
  name: '接口',
  ref: 'api',
  ownerId: String(developer.id),
  dueTime: date(86400000),
  description: '日期筛选',
  criteria: '按日期返回记录',
  cases: [{ name: '正常', steps: ['查询'], expected: '成功', importance: 'CORE' }]
}
const batch = {
  revision: plan.revision,
  taskSetVersion: plan.taskSetVersion,
  designVersion: plan.designVersion,
  tasks: [row, { ...row, name: '前端', ref: 'ui' }]
}
const invalid = JSON.parse(JSON.stringify(batch))
invalid.tasks[1].cases[0].steps = []
const fail = await api(a, root + '/tasks/batch', 'POST', invalid, 422)
assert.equal(fail.errors[0].path, '/tasks/1/cases/0/steps')
assert.equal((await api(a, root + '?view=planning')).existingTasks.length, 0)
const pair = await api(a, root + '/tasks/batch', 'POST', batch)
assert.equal(pair.tasks.length, 2)
assert.equal(pair.tasks[0].caseIds.length, 1)
await api(a, root + '/tasks/batch', 'POST', batch, 409)
const task = project + '/tasks/' + pair.tasks[0].code
assert.match(pair.tasks[0].code, /-T[0-9]+$/)
const first = await api(b, task)
assert.equal((await api(b, task.replace(/-T([0-9]+)$/, '-$1'))).code, pair.tasks[0].code)
await api(b, task.replace(/-T([0-9]+)$/, '-R$1'), 'GET', undefined, 404)
const note = await upload(b, task, '结果.txt', '联调完成')
const doc = {
  content: '联调',
  revision: first.revision,
  fileIds: [note],
  outputs: [{ kind: 'DOC', url: 'https://example.org/doc' }]
}
await api(b, task + '/progress', 'POST', { ...doc, authorId: manager.id }, 422)
const progress = await api(b, task + '/progress', 'POST', doc)
assert.equal(progress.progressType, 'NORMAL')
assert.equal(progress.status, 'DEV')
assert.equal(progress.outputIds.length, 1)
assert.equal((await api(b, task)).outputs[0].kind, 'DOC')
const beforeHistory = await dev.call(project + '/my-work')
const reference = 'https://github.com/example/shop/commit/' + 'abcdef12'.repeat(5)
const metadata = { message: '修复查询条件', additions: 12, deletions: 3 }
const commit = { url: reference, kind: 'COMMIT', commit: metadata }
const snapshot = await api(b, task)
const submit = (outputs, status = 200, key = randomUUID()) =>
  api(b, task + '/progress', 'POST', { content: '提交代码与说明', revision: snapshot.revision, outputs }, status, key)
await submit([{ ...commit, url: 'https://example.org/other' }], 422)
await submit([{ ...commit, commit: { ...metadata, author: 'forged' } }], 422)
await submit([{ ...commit, commit: { ...metadata, additions: -1 } }], 422)
await submit([{ ...commit, commit: { message: '缺少删除行数', additions: 1 } }], 422)
await submit([{ ...commit, url: reference + '?token=abc' }], 422)
await submit([commit, {url:reference.slice(0,-30)}],422)
const outputs = [commit, {url:'https://github.com/example/shop/pull/12'}, {kind:'REPO',url:'https://github.com/example/shop'}]
const receiptKey = randomUUID()
const recorded = await submit(outputs,200,receiptKey)
assert.deepEqual(await submit(outputs,200,receiptKey),recorded)
assert.equal(recorded.outputIds.length,3)
const returned = (await api(b, task)).outputs
assert.deepEqual(returned.find(o=>o.kind==='COMMIT').commit, metadata)
assert(returned.some(o=>o.kind==='PR'))
const feed = (await dev.call(project + '/output-feed')).outputs.filter(o=>o.progress_id===recorded.progressId)
assert.equal(feed.length,3)
assert(feed.every(o=>o.author_id===String(developer.id)))
assert.deepEqual(feed.find(o=>o.kind==='COMMIT').submitted_commit,metadata)
const own = await dev.call(project + '/my-work')
assert.equal(own.progressCount,beforeHistory.progressCount+1)
assert.equal(own.completed.length,beforeHistory.completed.length)
const personal = await dev.call(project + '/my-work/progress')
assert.equal(personal[0].id,recorded.progressId)
assert.equal(personal[0].output_count,3)
assert.equal(personal[1].file_count,1)
assert(!(await pm.call(project + '/my-work/progress')).some(o=>o.id===recorded.progressId))
const planned = date(0).slice(0,10)
const work = await pm.call(project + '/tasks', {
  name:'场地联络', ownerId:developer.id, taskMode:'GENERAL', sprintId:sid,
  milestones:[{name:'场地确认',plannedDate:planned}]
})
const target = project + '/tasks/' + work.code
const details = await api(b,target)
const node = details.milestones[0]
assert.equal(node.plannedDate,planned)
assert.equal(node.done,false)
const report = { revision:details.revision,content:'已确认时段',milestoneId:node.id }
await api(b,target+'/progress','POST',{...report,milestoneId:node.id==='1'?'2':'1'},422)
const receipt = await api(b,target+'/progress','POST',report)
assert.equal(receipt.progressType,'MILESTONE')
const after = await api(b,target)
assert.equal(after.status,'DEV')
assert.equal(after.milestones[0].done,true)
await api(b,target+'/progress','POST',{...report,revision:after.revision},422)
const gantt = await pm.call(project + '/timeline?afterId=0')
assert.equal(gantt.tasks.find(t=>t.id===work.id).points[0].milestone_id,node.id)
assert(!after.actions.includes('completeTask'))
assert.equal(after.completed,false)
await dev.call(tokens, make(['tasks:complete']), 'POST', 422)
const closer = await dev.call(tokens,make(['tasks:read','tasks:complete']))
for (const [path,result,status,completed] of [
  [target,'TASK_COMPLETED','ARCHIVED',true],
  [task,'SUBMITTED_FOR_TEST','WAIT_TEST',false]
]) {
  const state = await api(closer,path)
  assert.deepEqual(state.actions,['completeTask'])
  const body = {revision:state.revision,summary:'已按约定交付，请核验'}
  const url = path + '/complete'
  await api(b,url,'POST',body,403)
  await api(closer,url,'POST',{...body,taskMode:'GENERAL'},422)
  await api(closer,url,'POST',{...body,revision:body.revision-1},409)
  const key = randomUUID()
  const done = await api(closer,url,'POST',body,200,key)
  assert.deepEqual([done.result,done.status,done.completed],[result,status,completed])
  assert.deepEqual(await api(closer,url,'POST',body,200,key),done)
  assert.deepEqual(await api(closer,project+'/receipts/'+key),done)
  await api(b,project+'/receipts/'+key,'GET',undefined,403)
  const updated = await api(closer,path)
  assert.equal(updated.completed,completed)
  assert.equal(updated.status,status)
  assert(!updated.actions.includes('completeTask'))
  await api(closer,url,'POST',{...body,revision:updated.revision},422)
}
await dev.call(tokens + '/' + closer.tokenId, undefined, 'DELETE', 204)
const quick = await dev.call(tokens, { ...limited, expiresAt: date(1200) })
await new Promise((resolve) => setTimeout(resolve, 1350))
assert.equal((await api(quick, '/me', 'GET', undefined, 401)).errors[0].code, 'TOKEN_EXPIRED')
const rotated = await dev.call(tokens + '/' + b.tokenId + '/rotate', limited)
assert.equal((await api(b, '/me', 'GET', undefined, 401)).errors[0].code, 'TOKEN_REVOKED')
assert.deepEqual(await api(rotated, project + '/receipts/' + progress.requestId), progress)
await dev.call(tokens + '/' + rotated.tokenId, undefined, 'DELETE', 204)
await pm.call(tokens + '/' + a.tokenId, undefined, 'DELETE', 204)
console.log('Developer API · token lifecycle, ACL, attachment, version, rollback, task and progress receipts OK')
