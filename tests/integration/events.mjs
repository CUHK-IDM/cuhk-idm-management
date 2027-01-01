import assert from 'node:assert/strict'
import { randomUUID, createHash } from 'node:crypto'
import fs from 'node:fs'
import { client } from './client.mjs'

assert.equal(process.env.DELIVERY_FIXTURE,'isolated')
const [pm,dev,guest] = await Promise.all(JSON.parse(fs.readFileSync('.local/accounts.json')).slice(0,3).map(async u => {
  const c = client()
  c.user=await c.login(u.username,u.password)
  return c
}))
const key = randomUUID()
const suffix = key.slice(0,5).toUpperCase()
const code = 'EV'+suffix
const name = '云端协作 '+suffix
const project = await pm.call('/projects',{name,code})
const other = await pm.call('/projects',{name:name+' 二期',code:'ES'+suffix})
const root = '/projects/'+project.id
const api = '/meeting-import/projects'
const path = api+root.slice('/projects'.length)
const match = (c,q)=>c.call(api+'?query='+encodeURIComponent(q))
assert.equal((await match(dev,name)).status,'NOT_FOUND')
const me=await pm.call(root+'/me')
if (!me.restricted) await pm.call(root+'/role-restriction',{enabled:true,revision:me.settings.permission_revision},'PUT')
await pm.call(root+'/enroll',{userId:dev.user.id})
assert(!(await dev.call(root+'/me')).can.developer)
assert.equal((await match(pm,name)).matches[0].id,project.id)
assert.equal((await match(pm,'协作 '+suffix)).status,'AMBIGUOUS')
assert.equal((await match(dev,'协作'+suffix.toLowerCase())).status,'PARTIAL')
for(const q of [code.toLowerCase(),project.id,name.replace(' ','')]) {
  const result=await match(dev,q)
  assert.equal(result.status,'EXACT')
  assert.deepEqual(result.matches.map(x=>x.id),[project.id])
}
for(const q of [other.id,'%', '_',other.code]) assert.equal((await match(dev,q)).status,'NOT_FOUND')
await dev.call(api+'?query=%20',undefined,'GET',422)
const body={date:'2026-01-12',eventType:'TRAINING',name:'培训 '+suffix,
  summary:'确认事项　已讲解资料可见范围。',notes:'下一步安排　核对访客权限。',sourceKey:createHash('sha256').update(key).digest('hex')}
const endpoint=path+'/events'
const preview=endpoint+'?preview=true'
await guest.call(preview,body,'POST',403)
await dev.call(api+'/'+other.id+'/events',body,'POST',403)
await pm.call(root+'/enroll',{userId:guest.user.id})
const member=(await pm.call(root+'/people')).find(x=>x.user_id===String(guest.user.id))
await pm.call(root+'/members/'+member.member_id+'/roles',{revision:(await pm.call(root+'/me')).settings.permission_revision,roles:['GUEST']},'PUT')
assert.equal((await match(guest,name)).status,'NOT_FOUND')
await guest.call(preview,body,'POST',403)
assert.equal((await dev.call(endpoint,body)).status,'PREVIEW')
for (const bad of [{date:'2099-02-04'},{date:'2026-02-31'},{eventType:'RELEASE'},{summary:'x'.repeat(201)},{raw:'transcript'},{sourceKey:'bad'}])
  await dev.call(preview,{...body,...bad},'POST',422)
const post = endpoint+'?preview=false'
await dev.call(post,body,'POST',422)
const cookie=dev.cookie()
const csrf=decodeURIComponent(cookie.match(/XSRF-TOKEN=([^;]+)/)[1])
async function send(data,id,expected,includeCsrf=true) {
  const response=await fetch(process.env.DELIVERY_HOST+post,{
    method:'POST',body:data instanceof FormData?data:JSON.stringify(data),headers:{cookie,...(data instanceof FormData?{}:{'Content-Type':'application/json'}),
      ...(includeCsrf?{'X-XSRF-TOKEN':csrf}:{}),'Idempotency-Key':id}
  })
  const raw=await response.text()
  assert.equal(response.status,expected,raw.slice(0,130))
  if(expected===200)return JSON.parse(raw)
}
await send(body,key,403,false)
const [receipt,retry]=await Promise.all([send(body,key,200),send(body,key,200)])
assert.deepEqual(receipt,retry)
assert.equal(receipt.status,'EVENT_PUBLISHED')
assert.match(receipt.eventId,/^\d+$/)
assert.equal(receipt.projectId,project.id)
assert.deepEqual(await dev.call(path+'/receipts/'+key),receipt)
await pm.call(path+'/receipts/'+key,undefined,'GET',404)
await send({...body,name:'修改'},key,409)
await send({...body,name:'改名'},randomUUID(),409)
await send({...body,sourceKey:'a'.repeat(64)},randomUUID(),409)
const dup=await dev.call(preview,body)
assert.equal(dup.status,'DUPLICATE')
assert(dup.sameDay.some(x=>x.id===receipt.eventId))
assert.equal((await pm.call(root+'/events')).length,1)
const node=(await pm.call(root+'/milestones')).nodes.find(n=>n.id===receipt.eventId)
assert.equal(node.notes,body.summary+'\n'+body.notes)
assert.equal(node.kind,'TRAINING')
assert.equal(node.actual_day,body.date)
assert((await pm.call(root+'/timeline')).events.some(n=>n.id===receipt.eventId))
assert.equal(dup.existingEventId,receipt.eventId)
const retitled=await dev.call(preview,{...body,name:'同一来源重新提炼 '+suffix})
assert.equal(retitled.existingEventId,receipt.eventId)
assert.equal(retitled.existingName,body.name)
assert.equal((await dev.call(preview,{...body,sourceKey:'a'.repeat(64)})).existingEventId,'')
function fileData(files,event) {
  const form = new FormData()
  if(event) form.append('event',JSON.stringify(event))
  for(const [name,text] of files)form.append('files',new Blob([text]),name)
  return form
}
const original=[['现场纪要.pdf','%PDF-1.7\nSUMMARY'],['发言整理.txt','逐字记录']]
const addFiles=endpoint+'/'+receipt.eventId+'/originals'
await guest.call(addFiles,fileData(original),'POST',403)
const initial=await dev.call(addFiles,fileData(original))
assert.equal(initial.added,2)
assert.equal(initial.skipped,0)
const again=await dev.call(addFiles,fileData([['同一份.pdf',original[0][1]],['发言整理.txt','校对版']]))
assert.equal(again.added,1)
assert.equal(again.skipped,1)
assert.equal(initial.folderId,again.folderId)
const otherEvent={...body,name:'例会 '+suffix,eventType:'MEETING',sourceKey:createHash('sha256').update(randomUUID()).digest('hex')}
const multipart=(files,event=otherEvent,id=randomUUID(),expected=200)=>send(fileData(files,event),id,expected)
await multipart([...original,['wrong.pdf','wrong']],otherEvent,randomUUID(),422)
assert.equal((await pm.call(root+'/events')).length,1)
const secondKey=randomUUID()
const second=await multipart(original,otherEvent,secondKey)
assert.equal(second.archived,2)
assert.notEqual(initial.folderId,second.folderId)
assert.deepEqual(await multipart(original,otherEvent,secondKey),second)
await multipart([original[0]],otherEvent,secondKey,409)
const kb=await dev.call(root+'/knowledge')
const top=kb.folders.filter(f=>f.name==='会议交流'&&!f.parent_id)
assert.equal(top.length,1)
const sub=kb.folders.filter(f=>f.parent_id===top[0].id)
assert.equal(sub.length,2)
assert.equal(sub.find(f=>f.id===initial.folderId).name,body.date+' '+body.name)
assert.equal(sub.find(f=>f.id===second.folderId).name,body.date+' '+otherEvent.name)
const stored=(await dev.call(root+'/knowledge?folderId='+initial.folderId)).items
assert.equal(stored.length,3)
assert(stored.every(x=>x.canEdit && x.parent_id===initial.folderId))
assert(stored.some(x=>x.name==='发言整理 (2).txt'))
const downloaded=stored.find(x=>x.name===original[0][0])
assert.equal(await dev.call(downloaded.full_path.startsWith('/')?'/lfs'+downloaded.full_path:downloaded.full_path),original[0][1])
const board=await pm.call(root+'/milestones')
assert.equal(board.originals.filter(x=>x.event_id===receipt.eventId).length,3)
assert(board.originals.filter(x=>x.event_id===second.eventId).every(x=>x.folder_id===second.folderId))
await pm.call(root+'/events/'+second.eventId,undefined,'DELETE')
assert.equal((await pm.call(root+'/knowledge?folderId='+second.folderId)).items.length,2)
const manualData=()=>{
  const form=new FormData()
  form.append('event',new Blob([JSON.stringify({name:'手工会议 '+suffix,plannedDate:body.date,eventType:'MEETING'})],{type:'application/json'}))
  form.append('originals',new Blob(['会议记录']),'会议记录.txt')
  return form
}
const manualPath=root+'/events/0/with-originals'
await dev.call(manualPath,manualData(),'POST',422)
const manual=await pm.call(manualPath,manualData())
const historic=await dev.call(preview,{...otherEvent,name:'手工会议 '+suffix})
assert.equal(historic.existingEventId,manual.id)
assert.equal((await dev.call(endpoint+'/'+manual.id+'/originals',fileData([original[0]]))).added,1)
await pm.call(root+'/events/'+manual.id,undefined,'DELETE')
console.log('知识库单场归档、原件补传、重复及同名文件、权限和下载验证通过')
await dev.call(root+'/events/'+receipt.eventId,undefined,'DELETE',422)
await pm.call(root+'/events/'+receipt.eventId,undefined,'DELETE')
console.log('成员会话、跨项目隔离、访客、模糊匹配、查重、并发、回执和双视图通过')