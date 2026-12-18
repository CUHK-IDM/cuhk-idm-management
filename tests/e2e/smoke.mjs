import { browser, session, data, web, consoleUrl } from './browser.mjs'
import assert from 'node:assert/strict'
const base = web + '/projects/' + data.pid + '/'
try {
  const a = await session()
  await a.goto(base + 'boards/' + data.sid)
  await a.locator('.column-title').first().waitFor()
  await a.waitForTimeout(700)
  console.log('columns', await a.locator('.column-title').allTextContents())
  assert.equal(await a.locator('.column-title').count(), 4)
  assert.deepEqual((await a.locator('.column-title').allTextContents()).map(x=>x.trim()), ['待开始','处理中','测试中','已完成'])
  const col = await a.locator('.issue-group-column').last().boundingBox()
  assert(col.x + col.width <= 1440, '第四列需完整可见')
  await a.screenshot({ path: '.local/board.png' })
  await a.locator('.issue-card-body').first().click()
  await a.locator('.flow-box').first().waitFor()
  await a.waitForTimeout(400)
  await a.screenshot({ path: '.local/panel.png' })
  for (let [route, label] of [
    ['teams', '成员与小组'],
    ['work/mine', '我的任务'],
    ['metrics', '团队看板'],
    ['releases', '版本发布'],
    ['docs', '知识库'],
    ['test/plans', '测试计划']
  ]) {
    await a.goto(base + route)
    await a.waitForTimeout(950)
    const txt = await a.locator('body').innerText()
    console.log(route, txt.slice(0, 170).replaceAll('\n', ' '))
    await a.screenshot({ path: '.local/' + route.replace('/', '-') + '.png' })
    assert(txt.includes(label), route)
  }
  const b = await session(0, true)
  await b.goto(consoleUrl + '/users')
  await b.getByText('批量导入').first().click()
  await b.getByText('下载模板').waitFor()
  console.log('admin OK')
} finally {
  await browser.close()
}
