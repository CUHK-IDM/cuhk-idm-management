import { browser, session, data, web, consoleUrl } from './browser.mjs'
import assert from 'node:assert/strict'
const base = web + '/projects/' + data.pid
try {
  const [a, b] = await Promise.all([session(0), session(3)])
  const target = base + '/boards/' + data.sid
  for (const page of [a, b]) {
    await page.addInitScript(()=>{
      const Original=window.WebSocket
      window.WebSocket=class extends Original {
        constructor(...args) {
          super(...args)
          if(this.url.includes('/ws/')) this.addEventListener('open',()=>{window.__deliveryBoardConnected=true})
        }
      }
    })
    page.on('websocket', (ws) => {
      if (!ws.url().includes('/ws/')) return
      console.log('board socket connected')
      ws.on('framereceived', () => console.log('board notification'))
      ws.on('socketerror', (err) => console.warn('socket error', err))
    })
  }
  await Promise.all([a.goto(target), b.goto(target)])
  await Promise.all([a, b].map((page) => page.locator('.issue-card-body').first().waitFor()))
  await Promise.all([a,b].map(page=>page.waitForFunction(()=>window.__deliveryBoardConnected===true)))
  await a.waitForTimeout(400)
  let title = '确认订单导出范围',
    now = Date.now().toString().slice(-5)
  let changed = '确认订单导出范围 · ' + now
  let card = a.locator('.issue-card-body').filter({ hasText: title }).first()
  const original = (await card.locator('.issue-name').innerText()).trim()
  async function rename(oldName, name) {
    await a.locator('.issue-card-body').filter({ hasText: oldName }).first().click()
    const input = a.locator('.issue-title-input textarea').first()
    await input.waitFor()
    await a.locator('.issue-edit-dialog .header-issue-code').waitFor()
    assert.equal(await input.inputValue(), oldName)
    await input.fill(name)
    const t = performance.now()
    const saved=a.waitForResponse(r=>r.request().method()==='PUT' && r.url().endsWith('/issues/'+data.iid))
    await a.locator('.issue-edit-dialog').getByRole('button', { name: '保存', exact: true }).click()
    assert.equal((await (await saved).json()).name,name)
    await b
      .locator('.issue-name')
      .filter({ hasText: new RegExp('^' + name + '$') })
      .first()
      .waitFor({ timeout: 5000 })
    console.log('update visible on second browser after', Math.round(performance.now() - t), 'ms')
  }
  await rename(original, changed)
  await a.waitForTimeout(450)
  await rename(changed, title)
  await b.waitForTimeout(500)
  assert(!(await b.getByText(changed).count()))
  await a.goto(base + '/releases')
  await a.getByText('V1.0.0', { exact: true }).first().click()
  await a.getByText('上线时的交付快照', { exact: false }).first().waitFor()
  await a.waitForTimeout(500)
  await a.screenshot({ path: '.local/release-checks.png' })
  console.log('snapshot visible')
} finally {
  await browser.close()
}
