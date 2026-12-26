import fs from 'node:fs'
import { client } from './client.mjs'
import assert from 'node:assert/strict'
const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
const { pid: p, sid: s } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const clients = await Promise.all(
  users.map(async (u) => {
    const c = client()
    c.user = await c.login(u.username, u.password)
    return c
  })
)
assert.equal(new Set(clients.map((c) => c.user.id)).size, 20)
const [admin, review, qa, dev, po, ops] = clients
const api = admin.call,
  root = '/projects/' + p
const project = await api(root),
  t = await api(root + '/teams')
const tasks = async () => (await api(root + '/tasks?sprintId=' + s)).tasks
const due = new Date(Date.now() + 5 * 86400000).toISOString()
const newItem = (name, idx) => ({
  name,
  priority: idx % 3 === 0 ? 'MAJOR' : 'NORMAL',
  sprintId: s,
  teamId: t.teams[idx % 2].id,
  dueTime: due,
  description: '演示数据：' + name,
  criteria: '验证操作路径，核对导出结果，保留回归记录。',
  ownerId: users[idx < 5 ? 3 : idx + 1].id,
  cases: idx < 6 ? [{ name: name + ' 主流程', steps: ['打开订单列表', '执行操作'], expected: '结果正确' }] : []
})
const sample = [
  '梳理空订单导出规则',
  '优化大文件下载进度提示',
  '增加导出操作审计',
  '验证日期筛选边界',
  '批量生成 Excel 表头',
  '统一财务时区配置',
  '导出失败支持重新尝试',
  '限制非财务账号访问',
  '核对优惠金额精度',
  '下载记录按时间排序',
  '回归订单列表搜索',
  '整理导出使用说明'
]
let board = await tasks()
for (let [idx, name] of sample.entries()) if (!board.some((i) => i.name === name)) await api(root + '/tasks', newItem(name, idx))
board = await tasks()
const idOf = (name) => board.find((i) => i.name === name).id
const owner = (name) => clients.find((c) => String(c.user.id) === board.find((i) => i.name === name).owner_id)
if (!fs.existsSync('.local/staged')) {
  for (let name of sample.slice(0, 8)) await owner(name).call('/tasks/' + idOf(name) + '/progress', { content: '开始处理：' + name })
  assert((await tasks()).filter((i) => i.status === 'DEV').length >= 8)
  console.log('unlimited development column verified')
  for (let i = 0; i < 4; i++) {
    const id = idOf(sample[i])
    const current = await api('/tasks/' + id)
    await owner(sample[i]).call('/tasks/' + id + '/complete', { revision: current.revision, summary: '核对权限与边界条件通过', links: ['OMS / 示例合并请求 #' + (35 + i)], auto: true })
  }
  assert((await tasks()).filter((i) => i.status === 'WAIT_TEST').length >= 4)
  await owner(sample[6]).call('/tasks/' + idOf(sample[6]) + '/blockers', { reason: '等待测试环境的任务队列就绪', helperId: users[5].id, untilAt: '2026-12-16T15:30:00' })
  fs.writeFileSync('.local/staged', 'ok')
}
const iid = idOf(sample[8])
const old = await api('/tasks/' + iid)
const edit = (row, description) => ({ revision: row.revision, name: row.name, sprintId: row.sprint_id, ownerId: row.owner_id, teamId: row.team_id, dueTime: row.due_time, priority: row.priority, description, criteria: row.criteria, collaboratorIds: row.collaborator_ids })
await api('/tasks/' + iid, edit(old, '财务导出规则与接口字段核对'), 'PUT')
await api('/tasks/' + iid, edit(old, '验证角色权限、业务时区与单次导出范围'), 'PUT', 409)
// 开启按角色限制时，小组只由项目经理维护
await dev.call(root + '/teams', { name: '临时协作组' }, 'POST', 403)
await api(root + '/teams', { name: '临时协作组' })
const tempTeam = (await api(root + '/teams')).teams.find((t) => t.name === '临时协作组')
const blockedTeam = root + '/teams/' + t.teams[0].id + '/deletion-blockers'
await dev.call(blockedTeam, undefined, 'GET', 403)
assert.deepEqual(await api(root + '/teams/' + tempTeam.id + '/deletion-blockers'), [])
assert((await api(blockedTeam)).some(x => x.id === idOf(sample[0]) && x.kind === 'TASK'))
await qa.call(root + '/teams/' + tempTeam.id, undefined, 'DELETE', 403)
await api(root + '/teams/' + tempTeam.id, undefined, 'DELETE')
await dev.call('/users/batch', { rows: [] }, 'POST', 403)
const file = '.local/doc-id'
let doc = fs.existsSync(file)
  ? await api('/docs/' + fs.readFileSync(file, 'utf8'))
  : await api('/docs', {
      name: '订单导出 · 验收规则',
      projectId: p,
      categoryId: t.categories[1].id,
      content: '<p>按财务时区筛选，核对金额与笔数。</p>'
    })
fs.writeFileSync(file, String(doc.id))
await api('/docs/' + doc.id, {
  ...doc,
  content: '<p>按财务时区筛选已支付订单。校验导出权限及金额，空结果保留表头。</p>'
})
await api('/docs/' + doc.id, doc, 'POST', 409)
await dev.call('/docs/' + doc.id, doc, 'POST', 403)
console.log('account permissions + optimistic concurrency OK')
const path = '/files/token?fileName=guide.txt&projectId=' + p + '&targetType=PROJECT_FILE'
if (!fs.existsSync('.local/upload')) {
  let token = await api(path)
  let blob = new FormData()
  blob.append('path', token.path)
  blob.append('targetFileName', token.targetFileName)
  blob.append('file', new Blob(['OMS regression sample']), 'guide.txt')
  let fullPath = await api('/files/upload', blob)
  await api('/files', {
    name: '订单导出验收说明.txt',
    projectId: p,
    fullPath,
    urlPrefix: '/lfs',
    targetType: 'PROJECT_FILE',
    type: 'OTHER',
    size: 21,
    storageProvider: 'LOCAL',
    folder: false
  })
  fs.writeFileSync('.local/upload', fullPath)
}
const download = '/lfs' + fs.readFileSync('.local/upload', 'utf8')
assert.equal(await dev.call(download), 'OMS regression sample')
await client().call(download, undefined, 'GET', 401)
console.log('authenticated upload and download OK')
const know = root + '/knowledge'
const folders = (await api(know)).folders
assert.equal(folders.length, 7)
const currentDoc = await api('/docs/' + doc.id)
const f = (await api(know + '?keyword=验收说明')).items[0]
assert.equal(f.canEdit,true)
await qa.call('/files',{name:'重复文件',projectId:p,folder:false,storageProvider:'LOCAL',
  targetType:'PROJECT_FILE',fullPath:f.full_path},'POST',422)
assert.equal((await qa.call(know + '?keyword=验收说明')).items[0].canEdit,false)
await qa.call(know + '/' + f.kind + '/' + f.id,{name:'不应更名'},'PUT',403)
await qa.call('/files/' + f.id,{name:'不应更名',projectId:p},'PUT',403)
await qa.call('/files/' + f.id,undefined,'DELETE',403)
await qa.call('/files?path='+encodeURIComponent(f.full_path),undefined,'DELETE',403)
assert.equal(await qa.call(download), 'OMS regression sample')
const own = await qa.call('/docs',{name:'权限验证文档',projectId:p,content:'原始内容'})
const docPath = '/docs/'+own.id
await dev.call(docPath,{...own,content:'不应保存',createdBy:dev.user},'POST',403)
await dev.call(docPath+'/public',{},'POST',403)
await dev.call(docPath+'/public',undefined,'DELETE',403)
await dev.call(docPath,undefined,'DELETE',403)
await dev.call(know+'/DOC/'+own.id,{name:'不应移动',revision:own.revision,folderId:currentDoc.folderId},'PUT',403)
const edited = await qa.call(docPath,{...own,content:'作者编辑'})
const managed = await api(docPath,{...edited,content:'管理者编辑'})
assert.equal(String(managed.createdBy.id),String(qa.user.id))
await qa.call(docPath,undefined,'DELETE')
const folder = await qa.call('/files',{projectId:p,targetType:'PROJECT_FILE',folder:true,name:'用户目录'})
await dev.call(know+'/FOLDER/'+folder.id,{name:'尝试移动目录'},'PUT',403)
await qa.call(know+'/FOLDER/'+folder.id,{name:'本人目录'},'PUT')
await api('/files/'+folder.id,undefined,'DELETE')
await api(know + '/' + f.kind + '/' + f.id, { name: f.name, folderId: currentDoc.folderId }, 'PUT')
assert.equal((await api(know + '?folderId=' + currentDoc.folderId)).items.length, 2)
await api(know + '/FOLDER/' + folders[0].id, { folderId: folders[0].id, name: 'loop' }, 'PUT', 422)
console.log('knowledge + folder loop OK')
const times = Array.from({ length: 10 }, () => [])
const dt = [],
  routes = [
    root,
    '/sprints/' + s,
    root + '/board',
    root + '/my-work',
    '/tasks/' + iid,
    root + '/teams',
    root + '/tasks'
  ]
await Promise.all(
  clients.map(async (c, i) => {
    for (let n = 0; n < 10; n++) {
      let tic = performance.now()
      if (n === 5) await c.call('/issues/search', { projectId: p, pageSize: 20, page: 1 })
      else await c.call(routes[(i + n) % routes.length])
      dt.push(performance.now() - tic)
      times[n].push(Math.round(performance.now() - tic))
    }
  })
)
console.log(
  'Each batch max',
  times.map((t) => Math.max(...t))
)
const p95 = dt.sort((a, b) => a - b)[Math.ceil(dt.length * 0.95) - 1]
console.log('20 sessions', dt.length, 'requests p95', Math.round(p95), 'ms')
assert(p95 < 1000)

// Keep the data change confined to the disposable project. The writer refreshes
// from its POST response. All other logged-in users must receive the event.
if (process.env.DELIVERY_FIXTURE === 'isolated') {
  const endpoint = new URL('/websocket/' + p + '/' + s, process.env.DELIVERY_HOST)
  endpoint.protocol = 'ws:'
  const connected = clients.map((c) => {
    const ws = new WebSocket(endpoint, { headers: { Cookie: c.cookie() } })
    const seen = new Set()
    ws.addEventListener('message', ({ data }) => {
      const event = JSON.parse(data)
      if (event.eventType === 'DELIVERY' && event.kind === 'ISSUE') seen.add(event.id)
    })
    return { ws, seen }
  })
  try {
    await Promise.all(
      connected.map(
        ({ ws }) =>
          new Promise((resolve, reject) => {
            const timer = setTimeout(() => reject(new Error('WebSocket 连接超时')), 7000)
            // HTTP 101 后仍可能未注册到项目消息池，等待应用层确认。
            const ready = ({data}) => {
              const event = JSON.parse(data)
              if (event.eventType !== 'DELIVERY' || event.kind !== 'READY' || event.id !== String(p)) return
              clearTimeout(timer)
              ws.removeEventListener('message', ready)
              resolve()
            }
            ws.addEventListener('message', ready)
            ws.addEventListener(
              'error',
              () => {
                clearTimeout(timer)
                reject(new Error('WebSocket 连接失败'))
              },
              { once: true }
            )
          })
      )
    )
    const start = performance.now()
    const created = await api(root + '/tasks', { ...newItem('协作通知核对', 1), cases: [] })
    const notified = () => connected.slice(1).filter(({ seen }) => seen.has(created.id)).length
    while (performance.now() - start < 6000 && notified() < 19) await new Promise((resolve) => setTimeout(resolve, 30))
    assert.equal(notified(), 19)
    const latency = Math.round(performance.now() - start)
    await Promise.all(
      clients.map(async (c) => {
        const board = await c.call(root + '/board?sprintId=' + s)
        assert(board.tasks.some((i) => i.id === created.id && i.name === created.name))
      })
    )
    console.log(
      '20 sessions: 19/19 other users received the board event within',
      latency,
      'ms, 20/20 read the saved card'
    )
  } finally {
    for (const { ws } of connected) ws.close()
  }
}

// Project-wide sharing, optimistic locking, and link-only storage.
const links = root + '/knowledge/links'
const shared = { name: '安装包与演示资料', url: 'https://drive.example.org/share/abc?x=1#file', accessCode: 'ab21' }
for (const url of ['file:///tmp/abc', 'javascript:void(0)', '//example.org', 'https://a:b@example.org']) {
  await dev.call(links, { ...shared, url }, 'POST', 422)
}
const createdLink = await dev.call(links, shared)
const matches = await qa.call(know + '?keyword=演示资料')
assert.equal(matches.items[0].kind, 'LINK')
assert.equal(matches.items[0].id, createdLink.id)
assert.equal(matches.items[0].share_url, shared.url)
assert.equal((await dev.call(know + '?keyword=ab21')).items.length, 0)
assert(!(await api(know)).items.some((i) => i.kind === 'LINK'))
const result = await qa.call(links + '?keyword=' + encodeURIComponent('演示资料'))
assert.equal(result.items.length, 1)
const savedLink = result.items[0]
assert.equal(savedLink.id, createdLink.id)
assert.equal(savedLink.accessCode, shared.accessCode)
assert.equal(savedLink.url, shared.url)
const editUrl = links + '/' + createdLink.id
assert.equal(savedLink.canEdit,false)
await qa.call(editUrl,{...shared,revision:0},'PUT',403)
await qa.call(editUrl+'?revision=0',undefined,'DELETE',403)
await dev.call(editUrl, { ...shared, name: '已更新', revision: 0 }, 'PUT')
await dev.call(editUrl, { ...shared, revision: 0 }, 'PUT', 409)
await dev.call(editUrl + '?revision=0', undefined, 'DELETE', 409)
await api(editUrl + '?revision=1', undefined, 'DELETE')
assert.equal((await dev.call(links)).items.length, 0)
console.log('shared links, revision checks, invalid URLs and removals OK')

const description = '项目成员共同维护的说明'
const currentProject = await dev.call(root)
await dev.call(root, { ...currentProject, description, archived: true, deleted: true }, 'PUT')
const updatedProject = await api(root)
assert.equal(updatedProject.description, description)
assert(!updatedProject.archived && !updatedProject.deleted)
assert.equal(updatedProject.owner.id, currentProject.owner.id)
const last = users.at(-1)
const memberRoute = root + '/members/' + t.members.find((m) => m.user_id === last.id).id
await dev.call(memberRoute + '/guest', {}, 'PUT', 403)
await api(memberRoute + '/guest', {}, 'PUT')
const guest = clients.at(-1)
await guest.call(links)
await guest.call(links, shared, 'POST', 403)
await guest.call(root + '/releases', { name: '只读访客' }, 'POST', 403)
await guest.call(root + '/teams', { name: '只读访客' }, 'POST', 403)
await guest.call(root + '/tasks', newItem('只读访客', 1), 'POST', 403)
await guest.call('/tasks/' + iid + '/progress', { kind: 'COMMENT', content: '访客评论' }, 'POST', 403)
assert.deepEqual((await guest.call(root + '/me')).roles, ['GUEST'])
assert((await guest.call(root + '/board')).tasks.length > 0)
await api(memberRoute + '/developer', {}, 'PUT')
assert.deepEqual((await guest.call(root + '/me')).roles, ['DEV'])
console.log('Collaborative project editing, owner-only membership and read-only guest verified')
