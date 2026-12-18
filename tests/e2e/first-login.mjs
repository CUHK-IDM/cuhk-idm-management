import { browser, session, web, consoleUrl } from './browser.mjs'
import { randomBytes } from 'node:crypto'
import assert from 'node:assert/strict'
if (process.env.DELIVERY_FIXTURE !== 'isolated') throw Error('限定隔离测试环境')
try {
  const staff = await session(0, true)
  await staff.goto(consoleUrl + '/users')
  await staff.getByText('批量导入').first().click()
  await staff.locator('input[type=file][accept=".csv"]').setInputFiles({
    name: 'test.csv',
    mimeType: 'text/csv',
    buffer: Buffer.from('用户名,姓名,小组,项目角色,业务职责\ntrial,初次登录检查,,项目成员,开发')
  })
  const created = staff.waitForResponse((r) => r.url().endsWith('/users/batch'))
  await staff.getByText('创建 1 个账号').click()
  const response = await created
  assert(response.ok())
  const [{ password }] = await response.json()
  const page = await browser.newPage({ locale: 'zh-CN' })
  page.setDefaultTimeout(20000)
  await page.goto(web + '/login')
  await page.locator('.login-form input').first().fill('trial')
  await page.locator('.login-form input[type=password]').fill(password)
  await page.locator('.btn-login').click()
  const next = randomBytes(16).toString('hex')
  await page.getByPlaceholder('新密码，至少 8 位').fill(next)
  await page.getByPlaceholder('再次输入新密码').fill(next)
  await page.getByText('修改密码并重新登录').click()
  await page.waitForURL((u) => !u.pathname.includes('login'))
  assert.equal((await page.request.get(web + '/api/projects')).status(), 200)
  console.log('CSV creation + first-password browser login OK')
} finally {
  await browser.close()
}
