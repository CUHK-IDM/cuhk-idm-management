// 在浏览器中模拟网关无响应，不向线上或真实账号发送凭据。
import { browser, web, users } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  const page = await browser.newPage({ locale: 'zh-CN' })
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  const form = page.locator('.login-form')
  const button = form.locator('.btn-login')
  const msg = page.locator('.alert-container')
  let posts = 0
  let failure = 'csrf'
  await page.route('**/api/csrf', (route) => {
    if (failure !== 'csrf') return route.continue()
  })
  await page.route('**/api/login', (route) => {
    posts++
    if (failure === 'login') return
    if (failure === 'wrong') return route.fulfill({ json: { status: '401.1' } })
    if (failure === 'down') return route.fulfill({ status: 503, body: '' })
    return route.continue()
  })
  await page.goto(web + '/login')
  await form.locator('input').first().fill(users[1].username)
  const password = form.locator('input[type=password]')
  await password.fill(users[1].password)
  async function check(text, expected) {
    await button.click()
    await password.press('Enter')
    await msg.getByText(text).waitFor({ timeout: 16000 })
    assert.equal(await button.isEnabled(), true)
    assert.equal(posts, expected)
  }
  await check(/登录前校验超时/, 0)
  failure = 'login'
  await check(/登录请求超时/, 1)
  failure = 'wrong'
  await button.click()
  await msg.getByText(/密码错误/).waitFor()
  failure = 'down'
  await button.click()
  await msg.getByText(/暂时无法连接/).waitFor()
  failure = null
  await password.press('Enter')
  await page.waitForURL((url) => url.pathname.startsWith('/projects/'))
  assert.equal(posts, 4)
  assert.deepEqual(errors, [])
  console.log('校验超时、登录超时、回车防重、错误密码、服务不可用、重试成功 OK')
} finally {
  await browser.close()
}
