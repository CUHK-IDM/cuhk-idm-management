import assert from 'node:assert/strict'
import { api, root, seedTask, browser, restrict, session, base, drawer } from './browser.mjs'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  const pm = await api(0),
    dev = await api(1),
    qa = await api(2)
  await restrict(pm, true)
  const name = '用例入口验证' + Date.now()
  const task = await seedTask(pm, name, 1, { cases: [] })
  const endpoint = '/tasks/' + task.id + '/cases'
  assert((await pm.call(root + '/case-targets')).some((t) => t.id === task.id && t.case_count === 0))
  assert(!(await dev.call(root + '/case-targets')).some((t) => t.id === task.id))
  await dev.call(endpoint, { name: '越权写入', steps: ['选择任务'], expected: '不能写入' }, 'POST', 403)
  const page = await session(0)
  await page.goto(base + 'tasks')
  assert.equal(await page.getByRole('tab', { name: '全部用例' }).count(), 0)
  await page.locator('.left-menu').getByText('测试用例', { exact: true }).click()
  await page.waitForURL(base + 'cases')
  await page.getByRole('button', { name: '新增测试用例' }).click()
  const dialog = page.locator('.el-dialog').filter({ hasText: '新增测试用例' })
  await dialog.locator('.el-select').click()
  await page.getByRole('option', { name: new RegExp(name) }).click()
  const save = dialog.getByRole('button', { name: '保存用例' })
  await save.click()
  await page.getByText(/请填写用例名称/).waitFor()
  await dialog.getByPlaceholder('例如：按状态筛选后导出').fill(name + ' 主路径')
  await dialog.getByPlaceholder(/例如：在订单列表/).fill('打开项目')
  await dialog.getByPlaceholder(/例如：导出的文件/).fill('展示项目成员')
  await save.click()
  await dialog.waitFor({ state: 'hidden' })
  await page
    .locator('.el-table')
    .getByText(name + ' 主路径')
    .first()
    .waitFor()
  assert.equal((await pm.call(endpoint)).length, 1)
  await page
    .locator('.el-table')
    .getByRole('button', { name: new RegExp(name) })
    .first()
    .click()
  await drawer(page)
    .getByText(name + ' 主路径', { exact: false })
    .first()
    .waitFor()
  const started = await dev.call('/tasks/' + task.id + '/start', {
    revision: (await dev.call('/tasks/' + task.id)).revision
  })
  const submitted = await dev.call('/tasks/' + task.id + '/complete', {
    revision: started.revision,
    summary: '准备验证',
    testerId: qa.user.id
  })
  await qa.call('/tasks/' + task.id + '/test/start', { revision: submitted.revision })
  assert((await qa.call(root + '/case-targets')).some((t) => t.id === task.id && t.currentRound))
  await qa.call(endpoint, { name: '测试中补充', steps: ['检查'], expected: '完成' })
  assert.equal((await qa.call('/tasks/' + task.id)).current_round.case_snapshot.length, 2)
  console.log('用例单独菜单、零用例任务新增、抽屉定位、越权拒绝与测试中补充 OK')
} finally {
  await browser.close()
}
