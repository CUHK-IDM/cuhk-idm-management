import assert from 'node:assert/strict'
import fs from 'node:fs'
import { randomUUID } from 'node:crypto'
import { client } from './client.mjs'

assert.equal(process.env.DELIVERY_FIXTURE,'isolated')
const users=JSON.parse(fs.readFileSync('.local/accounts.json'))
const admin=client(), dev=client(), newcomer=client()
const person=await admin.login(users[0].username,users[0].password)
const member=await dev.login(users[1].username,users[1].password)
const call=admin.call
const code='WF'+randomUUID().slice(0,5).toUpperCase()
const p=await call('/projects',{name:'轻量流程'+code,code})
const root='/projects/'+p.id
const meta=()=>call(root+'/me')
const switchMode=async (key,enabled)=>call(root+'/workflow/'+key,{revision:(await meta()).settings.permission_revision,enabled},'PUT')
assert(!(await meta()).menus.includes('cases'))
assert((await meta()).can.developer)
const templates=(await call(root+'/help-scope')).developer
assert.deepEqual(templates.map(t=>t.id),['design','plan','progress'])
assert.doesNotMatch(templates.find(t=>t.id==='plan').prompt,/testerId|cases|测试人|用例/)
await call('/users/batch',{projectId:p.id,rows:[{username:'batch.'+code,nickname:'待导入',roles:['TEST']}]},'POST',422)
const candidates=await call(root+'/member-candidates')
assert(candidates.some(c=>c.id===String(member.id)))
const enrolled=await call(root+'/enroll',{userId:member.id})
await call(root+'/enroll',{userId:member.id},'POST',422)
const reg={username:'wf.'+code,password:randomUUID()}
await dev.call(root+'/enroll',reg,'POST',403)
const registered=await call(root+'/enroll',reg)
assert(!registered.password)
assert((await newcomer.login(reg.username,reg.password)).mustChangePassword)
assert((await call(root+'/people')).some(c=>c.user_id===registered.userId))
assert(!(await dev.call(root+'/me')).can.developer)
assert(!(await dev.call(root+'/help-scope')).developer)
const path='/developer/v1/personal-tokens'
const opts={name:'流程核验',scopes:['tasks:read','tasks:complete'],projectIds:[p.id],expiresAt:new Date(Date.now()+600000)}
await dev.call(path,opts,'POST',403)
await dev.call(root+'/workflow/member-api',{enabled:true,revision:(await meta()).settings.permission_revision},'PUT',403)
await switchMode('member-api',true)
const token=await dev.call(path,opts)
const s=await call('/sprints',{project:{id:p.id},name:'排期',startDate:Date.now()-86400000,endDate:Date.now()+7*86400000})
const req=await call(root+'/requirements',{name:'通知改版',sprintId:s.id,ownerId:person.id})
const rp='/requirements/'+req.id
await call(rp+'/design/submit',{revision:req.revision,content:'更新通知内容'})
const input={name:'更新模板',taskMode:'DEVELOPMENT',requirementId:req.id,sprintId:s.id,ownerId:member.id,
  dueTime:new Date(Date.now()+86400000),description:'修改模板',criteria:'显示无误'}
const example={name:'校验',steps:['打开'],expected:'正确显示',importance:'CORE'}
const create=root+'/tasks'
await call(create,{...input,cases:[example]},'POST',422)
await call(create,{...input,testerId:member.id},'POST',422)
const task=await call(create,input)
const tp='/tasks/'+task.id
const host=process.env.DELIVERY_HOST || 'http://127.0.0.1:18080'
const readToken=()=>fetch(host+'/developer/v1'+root+'/tasks/'+task.code,{headers:{Authorization:'Bearer '+token.accessToken}})
const byNumber=await (await readToken()).json()
assert.equal(byNumber.testingEnabled,false)
assert(byNumber.actions.includes('completeTask'))
await switchMode('member-api',false)
assert.equal((await readToken()).status,403)
assert.equal(task.actions.finish,'')
assert(!('complete' in task.actions))
for(const uri of [tp+'/cases',tp+'/tester-options',tp+'/rounds',root+'/cases',root+'/case-targets'])
  await call(uri,undefined,'GET',403)
await call(tp+'/cases',example,'POST',403)
await call(tp+'/complete',{revision:task.revision,summary:'拒绝提测'},'POST',403)
await switchMode('member-api',true)
const finished=await fetch(host+'/developer/v1'+root+'/tasks/'+task.code+'/complete',{
  method:'POST',headers:{Authorization:'Bearer '+token.accessToken,'Content-Type':'application/json','Idempotency-Key':randomUUID()},
  body:JSON.stringify({revision:byNumber.revision,summary:'本人确认交付'})
})
assert.equal(finished.status,200)
assert.equal((await finished.json()).result,'TASK_COMPLETED')
assert.equal((await call(tp)).status,'ARCHIVED')
await switchMode('member-api',false)
assert.equal((await call(rp)).status,'DONE')
const removal=root+'/removal'
const taskUrl=removal+tp
await dev.call(taskUrl,undefined,'GET',403)
const first=await call(taskUrl)
await dev.call(taskUrl+'?version='+first.version,undefined,'DELETE',403)
await call(taskUrl+'?version='+first.version,undefined,'DELETE')
assert(!(await call(root+'/timeline')).tasks.some(t=>t.id===task.id))
await switchMode('testing',true)
const active=await call(create,{...input,name:'二次处理',cases:[example]})
const uri='/tasks/'+active.id
const doing=await dev.call(uri+'/start',{revision:active.revision})
const submitted=await dev.call(uri+'/complete',{revision:doing.revision,summary:'完成',testerId:member.id})
assert.equal(submitted.status,'WAIT_TEST')
await switchMode('testing',false)
const current=await call(uri)
assert.equal(current.status,'DEV')
assert.equal(current.tester_id,null)
assert.equal(current.actions.finish,'')
assert.equal(current.case_count,0)
await call(uri+'/test/start',{revision:current.revision},'POST',403)
await switchMode('testing',true)
assert.equal((await call(uri+'/cases')).length,1)
await switchMode('testing',false)
const del=removal+rp
const old=await call(del)
await call(create,{...input,name:'第三项'})
await call(del+'?version='+old.version,undefined,'DELETE',409)
const now=await call(del)
assert.equal(now.tasks,2)
await call(del+'?version='+now.version,undefined,'DELETE')
assert.equal((await call(root+'/timeline')).tasks.length,0)
await dev.call(path+'/'+token.tokenId,undefined,'DELETE')
await call(root+'/members/'+enrolled.memberId,undefined,'DELETE')
console.log('开关、注册、令牌收回、无测试交付和关联删除通过')
