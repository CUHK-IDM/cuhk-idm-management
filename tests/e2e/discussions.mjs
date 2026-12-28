import { browser, session, base, api, seedTask, drawer, restrict, day } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
const button = (el, name) => el.getByRole('button', { name, exact: true }).first().click()
try {
  const pm = await api(0)
  await restrict(pm, true)
  const task = await seedTask(pm, '协作成果验证', 1, {
    milestones: [{ name: '完成界面', plannedDate: day(1).slice(0, 10) }]
  })
  const page = await session(1)
  await page.goto(base + 'tasks?task=' + task.id)
  const d = drawer(page)
  await button(d, '开始任务')
  await d.getByPlaceholder('今天完成了什么、遇到什么问题、下一步做什么').fill('进展与成果演示')
  await button(d, '添加成果链接')
  await d.getByPlaceholder('粘贴 GitHub').fill('https://github.com/demo/repo/commit/1abc234')
  const title = '测试成果' + task.id
  await d.getByPlaceholder('成果名称').fill(title)
  await d.locator('.composer .el-select').last().click()
  await page.getByRole('option', { name: /完成界面/ }).click()
  await button(d, '提交进展')
  await d.locator('a').filter({ hasText: title }).first().waitFor()
  await button(d, '确认完成')
  const done = page.locator('.el-dialog').filter({ hasText: '确认完成并提交测试' })
  await done.getByPlaceholder('说明完成了哪些').fill('验证成果复用')
  await done.getByText(title, { exact: false }).first().click()
  await button(done, '确认完成')
  await d.locator('.badges').getByText('待测试', { exact: true }).waitFor()
  const saved = await pm.call('/tasks/' + task.id)
  assert.equal(saved.current_round.outputs[0].title, title)
  assert.equal(saved.outputs[0].milestone_name, '完成界面')
  await d.getByRole('tab', { name: '关联讨论' }).click()
  await d.getByText('发起关联讨论').click()
  await page.getByPlaceholder('话题标题').fill('讨论阶段成果')
  await page.getByPlaceholder('描述背景').fill('是否满足目标？')
  await button(page, '发布话题')
  await page.locator('article .cite').filter({ hasText: '协作成果验证' }).first().waitFor()
  await page.getByPlaceholder('写下你的回复').fill('已确认')
  await button(page, '发送回复')
  await page.getByText('已确认', { exact: true }).first().waitFor()
  await button(page, '采纳')
  await page.locator('.result').first().waitFor()
  // Simulate one transient failure, without consuming the public GitHub quota.
  let retryAt = 0
  await page.route('**/github/commits*', (route) => {
    if (!retryAt) retryAt = Date.now() + 2500
    const result = Date.now() < retryAt
      ? {state:'UNAVAILABLE',retry:true,retryAfter:3}
      : {state:'READY',commit:{sha:'1abc234'.padEnd(40,'0'),message:'补全恢复验证'}}
    return route.fulfill({json:{[saved.outputs[0].id]:result}})
  })
  await page.goto(base + 'tasks?view=outputs')
  await page.waitForURL(base + 'my')
  assert.equal(await page.getByText('成果汇总', {exact:true}).count(), 0)
  await page.locator('.bucket').filter({ hasText: '已完成' }).last().click()
  await page.getByText(/我的进展 ·/).click()
  await page.locator('.submission').filter({hasText: '进展与成果演示'}).first().click()
  await drawer(page).getByText(/系统会自动重试/).first().waitFor()
  await drawer(page).getByText('补全恢复验证').first().waitFor()
  const other = await session(5)
  await other.goto(base+'outputs?task='+task.id)
  await drawer(other).locator('a').filter({hasText:title}).first().waitFor()
  assert.equal(await other.getByText('成果汇总',{exact:true}).count(),0)
  console.log('节点、提测、讨论、自动恢复、个人进展与旧链接跳转 OK')
} finally {
  await browser.close()
}
