// 按角色限制权限：项目经理在页面上切换开关；开启后开发成员看不到需求和总览、不能新建任务；关闭后恢复。
import { browser, session, base, api, restrict, web, root } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const menu = async (page) => (await page.locator('.left-menu .el-menu-item').allInnerTexts()).map((x) => x.trim())
try {
  const pm = await api(0)
  await restrict(pm, false)
  const admin = await session(0)
  await admin.goto(base + 'teams')
  await admin.getByText('已关闭：所有正式成员').waitFor()
  await admin.locator('.mode .el-switch').click()
  const changed = admin.waitForResponse((r) => r.url().endsWith('/role-restriction') && r.request().method() === 'PUT')
  await admin.locator('.el-message-box .el-button--primary').click()
  assert((await changed).ok())
  await admin.getByText('已开启：各项操作按角色限制').waitFor()

  const dev = await session(1)
  await dev.goto(base)
  await dev.waitForURL(/\/my$/)
  let items = await menu(dev)
  assert(!items.includes('需求') && !items.includes('项目总览'), '开发看不到需求和总览：' + items.join('/'))
  await dev.goto(base + 'board')
  await dev.locator('.col-head').first().waitFor()
  assert.equal(await dev.getByRole('button', { name: '新建任务' }).count(), 0)
  // 直接访问需求接口仍被服务端拒绝
  assert.equal((await dev.request.get(web + '/api' + root + '/requirements')).status(), 403)

  const product = await session(4)
  await product.goto(base)
  await product.waitForURL(/\/overview$/)
  assert((await menu(product)).includes('需求'))
  await product.goto(base + 'requirements')
  await product.getByRole('button', { name: '新建需求' }).waitFor()
  console.log('Restricted: DEV menus and buttons hidden, server rejects, PRODUCT allowed OK')

  await restrict(pm, false)
  await dev.goto(base + 'board')
  await dev.getByRole('button', { name: '新建任务' }).waitFor()
  console.log('Unrestricted: member can create tasks OK')
  await restrict(pm, true)
} finally {
  await browser.close()
}
