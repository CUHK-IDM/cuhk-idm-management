import assert from 'node:assert/strict'
import fs from 'node:fs'
import { client } from './client.mjs'
import { empty, calculate, adopt } from '../../gogoscrum-web-client/src/v3/resources.js'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const { pid } = JSON.parse(fs.readFileSync('.local/baseline.json'))
const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
const [pm, dev, guest] = await Promise.all(
  [0, 1, users.length - 2].map(async (i) => {
    const c = client()
    await c.login(users[i].username, users[i].password)
    return c
  })
)
const base = '/projects/' + pid + '/resources/',
  url = base + 'test'
const data = empty()
data.deployedRoutes = 'HTTPS → API → 数据库'
data.promptBody = '核对开发范围'
data.demand.scene = '数据分析'
adopt(data, calculate(data.demand)[1])
data.cards[0].privateNote = 'not-for-members'
data.cards[0].price = 12345
data.cards[1].visible = false
const snapshot = await pm.call(url + '?draft=true')
const revision = Number(snapshot.revision)
const draft = { revision, data, publish: false }
const before = await dev.call(url)
const root = '/projects/' + pid
const visitor = (await pm.call(root + '/people')).find((x) => x.user_id === String(users.at(-2).id))
const set = async (roles) =>
  pm.call(
    root + '/members/' + visitor.member_id + '/roles',
    {
      roles,
      revision: (await pm.call(root + '/me')).settings.permission_revision
    },
    'PUT'
  )
await set(['GUEST'])
try {
  await guest.call(url, undefined, 'GET', 403)
} finally {
  await set(visitor.roles.split(','))
}
await dev.call(url + '?draft=true', undefined, 'GET', 403)
await dev.call(url, draft, 'PUT', 403)
await dev.call(url + '/preview', draft, 'POST', 403)
await pm.call(url, { ...draft, data: { ...data, setup: 'token=not-allowed' } }, 'PUT', 422)
const accessCard = (label, value, visible = true) => ({
  id: 'access' + (visible ? 'Open' : 'Hidden'), type: label, name: label, state: '已到位',
  need: '必需', visible, fields: [{ label, actual: value, shared: true }]
})
const checkCards = (cards, status = 200) =>
  pm.call(url + '/preview', { data: { ...data, cards } }, 'POST', status)
for (const url of ['https://x:y@site.org', 'https://site.org/?token=abc', 'javascript:alert(1)', 'app.example.com'])
  await checkCards([accessCard('项目访问地址', url)], 422)
for (const ip of ['127.0.0.1','10.0.0.1','192.168.1.1','::1','300.1.2.3','1.2.3.4:80'])
  await checkCards([accessCard('服务器公网 IP',ip)], 422)
await checkCards([accessCard('测试密码','forbidden')],422)
const projected = await checkCards([accessCard('项目访问地址','https://app.example.org/login'),accessCard('服务器公网 IP','1.1.1.1',false)])
assert.equal(projected.cards.length,1)
assert.equal(projected.cards[0].fields[0].actual,'https://app.example.org/login')
await checkCards([accessCard('服务器公网 IP','2606:4700:4700::1111')])
const saved = await pm.call(url, draft, 'PUT')
assert.equal(Number(saved.revision), revision + 1)
assert.deepEqual((await dev.call(url)).data, before.data)
await pm.call(url, draft, 'PUT', 409)
const pub = { revision: revision + 1, publish: true, data }
const preview = await pm.call(url + '/preview', pub, 'POST')
await pm.call(url, pub, 'PUT')
const fresh = (await dev.call(url)).data
assert.deepEqual(fresh, preview)
assert.equal(fresh.deployedRoutes, data.deployedRoutes)
assert.equal(fresh.promptBody, data.promptBody)
await pm.call(url + '/preview', { data: { ...data, promptBody: 'x'.repeat(4001) } }, 'POST', 422)
assert.equal(fresh.scene, '数据分析')
assert(!('health' in fresh.cards[0]))
await pm.call(url + '/preview', { data: { ...data, deployedRoutes: 'only-one' } }, 'POST', 422)
assert.equal(fresh.cards.length, 1)
assert.equal(fresh.cards[0].state, '待采购')
assert.equal(fresh.cards[0].fields.find((f) => f.label === '实例规格').goal, 'ecs.g8i.large')
assert.doesNotMatch(JSON.stringify(fresh), /not-for-members|price|plans|demand|privateNote/)
assert.equal((await dev.call(base + 'dev')).data, undefined)
assert.equal(
  (await pm.call(url + '?draft=true&version=' + (revision + 1))).data.cards[0].privateNote,
  'not-for-members'
)
console.log('资源权限、预览与公示、跨环境隔离、待采购规格、并发冲突、版本历史 OK')
