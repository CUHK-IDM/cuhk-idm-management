// V3 浏览器全流程：开始 → 提交进展 → 确认完成（自动分配测试）→ 测试通过 → 看板拖拽归档；含非法拖拽和缺用例提示。
import { browser, session, base, api, seedTask, drawer, restrict, users } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const status = (page, name) => drawer(page).locator('.badges').getByText(name, { exact: true }).waitFor()
try {
  const pm = await api(0)
  await restrict(pm, true)
  const run = String(Date.now())
  const exampleName = '浏览器全流程任务 ' + run
  const bareName = '浏览器缺用例任务 ' + run
  const task = await seedTask(pm, exampleName)
  const bare = await seedTask(pm, bareName, 1, { cases: [] })

  // ---------- 执行人：我的任务 → 开始 → 进展 → 确认完成 ----------
  const dev = await session(1)
  await dev.goto(base)
  await dev.waitForURL(/\/my$/)
  const card = dev.locator('.tc').filter({ hasText: exampleName }).first()
  await card.getByRole('button', { name: '开始任务' }).click()
  await status(dev, '执行中')
  await drawer(dev).getByPlaceholder('今天完成了什么、遇到什么问题、下一步做什么').fill('导出接口已完成，自测通过')
  await drawer(dev).getByRole('button', { name: '提交进展' }).click()
  await drawer(dev).getByText('导出接口已完成，自测通过').first().waitFor()
  await drawer(dev).getByRole('button', { name: '确认完成' }).click()
  const done = dev.locator('.el-dialog').filter({ hasText: '确认完成并提交测试' })
  await done.getByPlaceholder('说明完成了哪些内容、如何自测、需要测试特别注意的地方').fill('完成导出，含空结果处理')
  await done.getByText('将分配给').waitFor()
  await done.getByRole('button', { name: '确认完成' }).click()
  await status(dev, '待测试')
  await dev.screenshot({ path: '.local/v3-complete.png' })
  console.log('执行人：开始、进展、确认完成 OK')

  // 缺用例：确认完成不可用并给出原因
  await dev.goto(base + 'my?task=' + bare.id)
  await drawer(dev).getByRole('button', { name: '开始任务' }).click()
  await status(dev, '执行中')
  await drawer(dev).locator('.notice').filter({ hasText: '任务还没有测试用例' }).waitFor()
  assert(await drawer(dev).getByRole('button', { name: '确认完成' }).isDisabled(), '缺用例时确认完成按钮应为禁用')

  // ---------- 测试人：开始测试 → 全部通过 ----------
  const detail = await pm.call('/tasks/' + task.id)
  const ti = users.findIndex((u) => String(u.id) === String(detail.tester_id))
  assert(ti > 0, '已自动分配测试人')
  const qa = await session(ti)
  await qa.goto(base + 'my')
  await qa.locator('.tc').filter({ hasText: exampleName }).first().getByRole('button', { name: '开始测试' }).click()
  await status(qa, '测试中')
  const radios = drawer(qa).locator('.case').getByText('通过', { exact: true })
  console.log('result radios:', await radios.count())
  for (let i = 0; i < await radios.count(); i++) await radios.nth(i).click()
  // 另一个成员的操作会触发抽屉刷新，不能把本轮未提交的结果清空。
  const refreshed = qa.waitForResponse((r) => r.request().method() === 'GET' && r.url().endsWith('/tasks/' + task.id))
  await seedTask(pm, '测试录入期间的并发更新')
  await (await refreshed).finished()
  const progress = drawer(qa).getByText(/^已填写 1 \/ 1 条/)
  await progress.waitFor()
  console.log('progress:', await progress.textContent())
  await drawer(qa).getByRole('button', { name: '提交测试结论' }).click()
  await status(qa, '待归档')
  console.log('测试人：开始测试、录入结果、通过 OK')

  // ---------- 项目经理：看板非法拖拽提示、拖到已归档打开归档 ----------
  const a = await session(0)
  await a.goto(base + 'board')
  await a.locator('.col-head').first().waitFor()
  // 只保留本轮的两张卡片，避免累积的长列在自动拖放时触发滚屏。
  await a.getByRole('textbox', { name: '搜索任务' }).fill(run)
  await a.locator('.card').filter({ hasText: exampleName }).waitFor()
  const cells = a.locator('.row:not(.head)').first().locator('.cell')
  await a.locator('.card').filter({ hasText: bareName }).first().dragTo(cells.nth(4))
  await a.getByText('不能直接移到「已完成」').waitFor()
  await a.locator('.card').filter({ hasText: exampleName }).first().dragTo(cells.nth(4))
  const archive = a.locator('.el-dialog').filter({ hasText: '归档工作任务' })
  await archive.getByText('测试轮次').waitFor()
  await archive.getByPlaceholder('选填，例如：按期交付，导出性能满足要求').fill('浏览器回归归档')
  const archived = a.waitForResponse((r) => r.request().method() === 'POST' && r.url().endsWith('/tasks/' + task.id + '/archive'))
  await archive.getByRole('button', { name: '归档', exact: true }).click()
  assert.equal((await archived).status(), 200, '多人在线看板时，归档成功也必须返回成功响应')
  await status(a, '已归档')
  assert.equal((await pm.call('/tasks/' + task.id)).status, 'ARCHIVED')
  await a.screenshot({ path: '.local/v3-archived.png' })
  console.log('项目经理：看板拖拽归档 OK')
} finally {
  await browser.close()
}
