import { chromium } from 'playwright'
import fs from 'node:fs'
import { client } from '../integration/client.mjs'
const isolated = process.env.DELIVERY_FIXTURE === 'isolated'
export const web = 'http://127.0.0.1:' + (isolated ? 18083 : 18081)
export const consoleUrl = 'http://127.0.0.1:' + (isolated ? 18084 : 18082) + '/admin'
export const data = JSON.parse(fs.readFileSync('.local/baseline.json'))
export const users = JSON.parse(fs.readFileSync('.local/accounts.json'))
export const browser = await chromium.launch({ channel: process.env.CHROME_CHANNEL || 'chrome', headless: true })
export const root = '/projects/' + data.pid
export const base = web + root + '/'
export async function session(i = 0, admin = false, viewport = { width: 1440, height: 900 }) {
  let context = await browser.newContext({ viewport, locale: 'zh-CN', ...(viewport.width < 768 ? { isMobile: true, hasTouch: true } : {}) })
  const page = await context.newPage()
  page.setDefaultTimeout(15000)
  page.on('pageerror', (e) => console.error('UI', e.message.slice(0, 180)))
  page.on('response', (r) => {
    if (r.status() >= 400) console.log('HTTP', r.status(), r.url().split('?')[0].slice(0, 110))
  })
  let url = admin ? consoleUrl + '/login' : web + '/login'
  await page.goto(url)
  await page.locator('.login-form input').first().fill(users[i].username)
  await page.locator('.login-form input[type=password]').fill(users[i].password)
  await page.locator('.btn-login').click()
  await page.waitForURL((u) => !u.pathname.includes('login'))
  return page
}

// ---------- 通过接口准备数据（浏览器测试只验证界面，数据规则由集成测试覆盖） ----------
/** 账号序号：0 管理员（项目经理）1 林开发 2 陈测试 3 吴开发（组长）4 王产品 5 李运维 6 刘浩（测试） */
export async function api(i = 0) {
  const c = client()
  c.user = await c.login(users[i].username, users[i].password)
  return c
}
export const day = (n, h = 18) => {
  const d = new Date(Date.now() + n * 86400000)
  d.setHours(h, 0, 0, 0)
  return d.toISOString()
}
/** 设置「按角色限制权限」开关为指定状态。 */
export async function restrict(pm, enabled) {
  const me = await pm.call(root + '/me')
  if (me.restricted !== enabled) await pm.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled }, 'PUT')
}
/** 创建一项内部安排任务（带一条用例），负责人为指定账号。 */
export async function seedTask(pm, name, ownerIdx = 1, extra = {}) {
  const owner = await (await api(ownerIdx)).call(root + '/me')
  return pm.call(root + '/tasks', {
    name,
    sprintId: data.sid,
    ownerId: owner.userId,
    dueTime: day(3),
    description: '浏览器回归：' + name,
    criteria: '用例全部通过',
    cases: [{ name: name + ' · 主流程', steps: ['打开页面', '执行操作'], expected: '结果正确', importance: 'CORE' }],
    ...extra
  })
}
export const drawer = (page) => page.locator('.v3-task-drawer')
