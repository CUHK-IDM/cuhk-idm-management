// 实时同步：一个浏览器修改任务名称，另一个浏览器的看板在提交后推送更新。
import { browser, session, base, api, seedTask, drawer, restrict } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  const pm = await api(0)
  await restrict(pm, true)
  const task = await seedTask(pm, '同步检查任务')
  const [a, b] = await Promise.all([session(0), session(3)])
  for (const page of [a, b])
    await page.addInitScript(() => {
      const Original = window.WebSocket
      window.WebSocket = class extends Original {
        constructor(...args) {
          super(...args)
          const url = typeof args[0] === 'string' ? args[0] : String(args[0])
          window.__v3WsAll = (window.__v3WsAll || []).concat(url.split('?')[0])
          this.addEventListener('open', () => {
            window.__v3WsUrl = url
          })
          this.addEventListener('close', (ev) => {
            window.__v3WsClose = (window.__v3WsClose || '') + url + ':' + ev.code + ';'
          })
          this.addEventListener('message', (e) => {
            try {
              const m = JSON.parse(e.data)
              if (m?.eventType === 'DELIVERY' && m.kind === 'READY') window.__v3Connected = true
              if (m?.eventType === 'DELIVERY' && m.kind === 'ISSUE') {
                window.__v3LastRemote = Date.now()
                window.__v3RemoteCount = (window.__v3RemoteCount || 0) + 1
              }
            } catch {}
          })
        }
      }
    })
  await Promise.all([a.goto(base + 'board'), b.goto(base + 'board')])
  await Promise.all([a, b].map((p) => p.locator('.card').filter({ hasText: '同步检查任务' }).first().waitFor()))
  // 等待看板 WebSocket 连接建立
  await b.waitForTimeout(3000)
  console.log('WS urls a:', await a.evaluate(() => window.__v3WsAll))
  console.log('WS urls b:', await b.evaluate(() => window.__v3WsAll))
  console.log('WS connected a:', await a.evaluate(() => window.__v3Connected), 'b:', await b.evaluate(() => window.__v3Connected))
  console.log('WS close a:', await a.evaluate(() => window.__v3WsClose), 'b:', await b.evaluate(() => window.__v3WsClose))
  await Promise.all([a, b].map((p) =>
    p.waitForFunction(() => window.__v3Connected === true, { timeout: 15000 })
  ))
  async function rename(from, to) {
    await a.goto(base + 'board?task=' + task.id)
    await drawer(a).getByRole('button', { name: '修改信息' }).click()
    const form = a.locator('.el-dialog').filter({ hasText: '修改工作任务' })
    const input = form.getByPlaceholder('用动词开头，例如：实现订单导出接口')
    assert.equal(await input.inputValue(), from)
    await input.fill(to)
    const wsBefore = await b.evaluate(() => window.__v3RemoteCount || 0)
    const t = performance.now()
    const saved = a.waitForResponse((r) => r.request().method() === 'PUT' && r.url().endsWith('/tasks/' + task.id))
    await form.getByRole('button', { name: '保存修改' }).click()
    assert.equal((await (await saved).json()).name, to)
    // 等待 b 收到 WebSocket 推送（最多 8s）
    let wsAfter = wsBefore
    const wsDeadline = Date.now() + 8000
    while (wsAfter === wsBefore && Date.now() < wsDeadline) {
      await b.waitForTimeout(200)
      wsAfter = await b.evaluate(() => window.__v3RemoteCount || 0)
    }
    assert(wsAfter > wsBefore, '第二个浏览器未收到任务通知')
    console.log('WS push received on b:', wsAfter > wsBefore, '(before=' + wsBefore + ' after=' + wsAfter + ')')
    await b.locator('.card .name').filter({ hasText: new RegExp('^' + to + '$') }).first().waitFor({ timeout: 10000 })
    console.log('update visible on second browser after', Math.round(performance.now() - t), 'ms')
  }
  const changed = '同步检查任务 · ' + Date.now().toString().slice(-5)
  await rename('同步检查任务', changed)
  await rename(changed, '同步检查任务')
  await b.waitForTimeout(500)
  assert(!(await b.getByText(changed).count()))
  console.log('Realtime board sync OK')
} finally {
  await browser.close()
}
