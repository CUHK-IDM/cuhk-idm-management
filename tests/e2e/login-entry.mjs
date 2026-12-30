// 隔离账号验证登录首屏、项目选择与手动刷新。多项目场景只在浏览器里补第二行。
import { browser, web, users, root } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  for (const multi of [false, true]) {
    const page = await browser.newPage({ locale: 'zh-CN' })
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    const requests = []
    page.on('request', r => requests.push(new URL(r.url()).pathname))
    const count = path => requests.filter(url => url === '/api' + path).length
    if (multi) {
      await page.route('**/api/projects/search', async route => {
        const response = await route.fetch()
        const json = await response.json()
        json.results.push({ ...json.results[0], id: '99999', name: '另一个项目' })
        json.totalElements = 2
        await route.fulfill({ response, json })
      })
    }
    // 延迟权限接口，让侧栏、页头、看板同时等待同一次查询。
    await page.route('**/api/projects/*/me', async route => {
      await new Promise(resolve => setTimeout(resolve, 250))
      await route.continue()
    })
    const signup = page.waitForResponse(r => r.url().endsWith('/api/settings/signup'))
    await page.goto(web + '/login')
    await signup
    await page.locator('.login-form input').first().fill(users[1].username)
    await page.locator('.login-form input[type=password]').fill(users[1].password)
    const ready = page.waitForResponse(r => new URL(r.url()).pathname === '/api' + root + '/me')
    await page.locator('.btn-login').click()
    if (multi) {
      const rows = page.locator('.el-table__body .project-name')
      await rows.filter({ hasText: '另一个项目' }).first().waitFor()
      assert.equal(count('/projects/search'), 1)
      await rows.first().click()
    }
    await ready
    await page.locator('.board').first().waitFor()
    await page.getByText('我的任务', { exact: true }).first().waitFor()
    assert.equal(count('/csrf'), 1)
    assert.equal(count('/login'), 1)
    assert.equal(count('/projects/search'), 1)
    assert.equal(count(root), 1)
    assert.equal(count(root + '/me'), 1)
    const list = page.waitForResponse(r => r.url().endsWith('/api/projects/search'))
    await page.locator('.select-project').first().click()
    assert.ok((await list).ok())
    assert.equal(count('/projects/search'), 2)
    await page.reload()
    await page.locator('.board').first().waitFor()
    assert.equal(count(root), 2)
    assert.equal(count(root + '/me'), 2)
    assert.deepEqual(errors, [])
    await page.close()
    console.log((multi ? '多项目选择' : '单项目直达') + '、首屏请求去重、菜单按需加载、刷新权限 OK')
  }
} finally {
  await browser.close()
}
