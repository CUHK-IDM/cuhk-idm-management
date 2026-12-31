import { session, api, root, browser, base, restrict, seedTask, day, data } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  const pm = await api(),
    dev = await api(1)
  await restrict(pm, true)
  const tag = Date.now(),
    name = '交互回归' + tag
  const sprint = await pm.call('/sprints', {
    name,
    project: { id: data.pid },
    startDate: Date.now() + 86400000,
    endDate: Date.now() + 604800000
  })
  const path = root + '/sprints/' + sprint.id + '/deletion-blockers'
  assert.deepEqual(await pm.call(path), [])
  await dev.call(path, undefined, 'GET', 403)
  const req = await pm.call(root + '/requirements', {
    name: '排期确认' + tag,
    sprintId: sprint.id,
    ownerId: pm.user.id,
    reviewerId: pm.user.id,
    designDue: day(2)
  })
  const task = await seedTask(pm, '待移交' + tag, 1, { sprintId: sprint.id })
  const teamPath = root + '/teams/' + task.team_id + '/deletion-blockers'
  await dev.call(teamPath, undefined, 'GET', 403)
  const blockers = await pm.call(teamPath)
  assert(blockers.some((x) => x.id === task.id))
  assert(!blockers.some((x) => ['ARCHIVED', 'CANCELLED'].includes(x.status)))
  await pm.call(root + '/teams/' + task.team_id, undefined, 'DELETE', 422)
  const { today } = await pm.call(root + '/milestones')
  const event = await pm.call(root + '/events', {
    name: '迭代会议' + tag,
    eventType: 'MEETING',
    plannedDate: today,
    sprintId: sprint.id
  })
  const rows = await pm.call(path)
  assert.deepEqual(
    rows.map((x) => x.id),
    [req.id, task.id, event.id]
  )
  await pm.call('/sprints/' + sprint.id, undefined, 'DELETE', 422)
  const options = await pm.call(root + '/options')
  const team = options.teams.find((x) => String(x.id) === String(task.team_id))
  const page = await session()
  page.setDefaultTimeout(12000)
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  const btn = (name) => page.getByRole('button', { name, exact: true })
  const dialog = page.locator('.el-dialog:visible').last()
  const goto = async (url) => {
    console.log(url)
    await page.goto(base + url)
  }
  await goto('requirements')
  await btn('新建需求').click()
  await dialog.getByText(/需求编号由系统/).waitFor()
  await dialog.locator('.el-select').first().click()
  const opt = page.getByRole('option').filter({ hasText: name })
  await opt.waitFor()
  assert.match(await opt.innerText(), /\d{4}-\d\d-\d\d 至 \d{4}-\d\d-\d\d/)
  await opt.click()
  await goto('tasks?sprint=' + sprint.id)
  await btn('新建任务').click()
  await dialog.getByText(name, { exact: true }).waitFor()
  await dialog.getByText(/本迭代可选 0/).waitFor()
  await btn('查看全部迭代').click()
  assert(options.requirements.length > 0)
  const other = options.requirements[0]
  await dialog.locator('.el-select').nth(1).click()
  await page
    .getByRole('option')
    .filter({ hasText: other.code + ' ' })
    .first()
    .click()
  await dialog.getByText(/已保留跨迭代关联/).waitFor()
  await dialog.getByText(name, { exact: true }).waitFor()
  await goto('teams')
  await page.locator('.team').filter({ hasText: team.name }).first().getByText('删除', { exact: true }).click()
  await page.locator('.review a').filter({ hasText: task.name }).waitFor()
  assert.equal(await btn('确认删除').count(), 0)
  await goto('sprints')
  await btn('编辑 ' + name).click()
  await dialog.getByText(/仅从迭代大事记撤下/).waitFor()
  await btn('管理计划').click()
  await page.locator('.btn-delete-sprint').click()
  const review = page.locator('.review')
  await review.getByText(/还有关联记录/).waitFor()
  assert.equal(await review.locator('a').count(), 3)
  assert.equal(await btn('确认删除').count(), 0)
  await btn('重新检查').click()
  await review.getByText(/还有关联记录/).waitFor()
  await page.waitForTimeout(350)
  await page.screenshot({ path: '.local/blockers.png' })
  for (const [title, selector] of [
    [task.name, '.v3-task-drawer'],
    [req.name, '.delivery-page h2'],
    [event.name, '.el-dialog__title']
  ]) {
    const [detail] = await Promise.all([
      page.waitForEvent('popup'),
      review.locator('a').filter({ hasText: title }).click()
    ])
    await detail.locator(selector).filter({ hasText: title }).first().waitFor({ timeout: 12000 })
    await detail.close()
  }
  const empty = await pm.call('/sprints', {
    name: '空迭代' + tag,
    project: { id: data.pid },
    startDate: Date.now() + 86400000,
    endDate: Date.now() + 604800000
  })
  await goto('sprints')
  await btn('编辑 ' + empty.name).click()
  await btn('管理计划').click()
  await page.locator('.btn-delete-sprint').click()
  await btn('确认删除').click()
  await page.getByText('迭代已删除', { exact: true }).waitFor()
  assert(!(await pm.call(root + '/options')).sprints.some((s) => s.id === empty.id))
  await goto('teams')
  await btn('帮助手册').click()
  const book = page.locator('.project-manual')
  await book.getByText('项目设置', { exact: true }).first().click()
  await book.getByText('成员与小组', { exact: true }).first().waitFor()
  assert.deepEqual(await book.locator('ol li b').allTextContents(), ['项目信息', '成员与小组', '项目流程与接口', '标签管理'])
  assert.deepEqual(errors, [])
  console.log('删除保护、跨期关联和迭代日期检查通过')
} finally {
  await browser.close()
}
