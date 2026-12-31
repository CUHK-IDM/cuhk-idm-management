import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import fs from 'node:fs'
import { client } from './client.mjs'
import { empty } from '../../gogoscrum-web-client/src/v3/resources.js'

assert.equal(process.env.DELIVERY_FIXTURE,'isolated')
const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
const { pid } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const [pm,dev] = await Promise.all(users.slice(0,2).map(async u => {
  const c=client()
  await c.login(u.username,u.password)
  return c
}))
const base='/projects/'+pid+'/resources/dev'
const endpoint=base+'/technologies'
const token='/developer/v1/personal-tokens'
const make=scopes=>({name:'选型联调',expiresAt:new Date(Date.now()+1800000),projectIds:[pid],scopes})
const form=(body,revision=0,preview=false)=>{
  const fd=new FormData()
  fd.append('file',new Blob([body]),'input.xlsx')
  fd.append('revision',String(revision))
  fd.append('preview',String(preview))
  return fd
}
async function request(t, url, expected=200, body, key=randomUUID()) {
  const response=await fetch(process.env.DELIVERY_HOST+'/developer/v1'+url,{
    headers: {Authorization:'Bearer '+t.accessToken,'Idempotency-Key':key}, method:body?'POST':'GET',body
  })
  const raw=await response.text()
  assert.equal(response.status,expected,response.status>=400?raw.slice(0,160):url)
  return JSON.parse(raw)
}
const reader=make(['technology:read']), writer=make(['technology:read','technology:write'])
await dev.call(token,writer,'POST',403)
const a=await pm.call(token,writer), b=await dev.call(token,reader)
try {
  const snap=await request(a,endpoint)
  assert.equal(snap.categories['Web应用'].length,11)
  assert.equal(snap.categories['本地应用'].length,9)
  assert.deepEqual(await request(b,endpoint),snap)
  await request(b,endpoint+'/import',403,form('invalid'))
  await dev.call(endpoint+'/preview',form('invalid'),'POST',403)
  await pm.call(endpoint+'/preview',form('invalid'),'POST',422)
  const row={platform:'Web应用',category:'交付架构',module:'补充模块',web:'网页端'}
  const draft=await pm.call(base+'?draft=true')
  const data={...(draft.data||empty()),technologies:[row]}
  for(const change of [{category:'未知'},{url:'javascript:void(0)'},{web:''},{web:'password=abc'},{mac:'跨平台'}])
    await pm.call(base+'/preview',{data:{...data,technologies:[{...row,...change}]}},'POST',422)
  await pm.call(base+'/preview',{data:{...data,technologies:[row,row]}},'POST',422)
  if (process.env.TECH_EXCEL) {
    const file=fs.readFileSync(process.env.TECH_EXCEL)
    const preview=await pm.call(endpoint+'/preview',form(file))
    assert.equal(preview.filter(x=>x.platform==='Web应用').length,53)
    assert.equal(preview.filter(x=>x.platform==='本地应用').length,46)
    assert.equal(preview.filter(x=>x.url?.startsWith('https://')).length,99)
    const {revision}=await pm.call(base,{data,revision:draft.revision},'PUT')
    const origin=await request(b,endpoint)
    assert.deepEqual(origin.technologies,[row])
    const key=randomUUID()
    const post=(status=200,k=key)=>request(a,endpoint+'/import',status,form(file,revision),k)
    const plan=await request(a,endpoint+'/import',200,form(file,revision,true))
    assert.deepEqual(plan.technologies,preview)
    assert.deepEqual(await request(b,endpoint),origin)
    const receipt=await post()
    assert.equal(receipt.total,100)
    assert.deepEqual(await post(),receipt)
    assert.deepEqual(await request(a,'/projects/'+pid+'/receipts/'+key),receipt)
    await post(409,randomUUID())
    assert.equal(receipt.result,'TECHNOLOGY_PUBLISHED')
    assert.equal((await request(b,endpoint)).technologies.length,100)
    const next=await request(a,endpoint+'/import',200,form(file,revision+1,true))
    assert.equal(next.added,0)
    assert.equal(next.matched,99)
    console.log('Excel 双表、链接、预览、合并、回执重试、冲突及自动同步通过')
  }
  console.log('技术选型授权与校验通过')
} finally {
  await pm.call(token+'/'+a.tokenId,undefined,'DELETE')
  await dev.call(token+'/'+b.tokenId,undefined,'DELETE')
}
