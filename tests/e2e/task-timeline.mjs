import assert from 'node:assert/strict'
import { api, seedTask, session, browser, base, drawer } from './browser.mjs'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  const task = await seedTask(await api(), '短信登录 · 接口与回归验证')
  const p = await session(0)
  const entries = [
    ['FLOW', '2026-12-24T09:00:00', '王琪', { to: 'TODO', note: '创建任务' }],
    ['FLOW', '2026-12-24T10:20:00', '陈川', { from: 'TODO', to: 'DEV', note: '开始执行' }],
    ['PROGRESS', '2026-12-24T11:32:00', '陈川', { content: '完成短信发送与校验接口，等待联调。' }],
    ['BLOCK', '2026-12-24T15:12:00', '陈川', { content: '测试环境短信签名待审核。' }],
    ['UNBLOCK', '2026-12-25T10:12:00', '陈川', { content: '签名已通过审核，联调恢复。' }],
    [
      'PROGRESS',
      '2026-12-25T16:08:00',
      '陈川',
      { content: '登录与验证码重发联调通过，已覆盖过期场景。', milestone_name: '登录接口联调' }
    ],
    ['FLOW', '2026-12-25T16:30:00', '陈川', { from: 'DEV', to: 'TEST', note: '已提交第 1 轮测试' }],
    ['TEST', '2026-12-26T10:30:00', '唐可', { round_no: 1, conclusion: 'PASS' }],
    ['COMMENT', '2026-12-26T10:58:00', '王琪', { withdrawn: true, content: '不应显示的评论' }],
    ['FLOW', '2026-12-26T11:20:00', '王琪', { from: 'TEST', to: 'DONE', note: '已核对回归结果，任务归档。' }]
  ].map(([kind, at, actor_name, rest], index) => ({ kind, at, actor_name, id: String(index), ...rest }))
  await p.route('**/api/tasks/' + task.id + '/timeline', (route) => route.fulfill({ json: entries }))
  const url = base + 'tasks?task=' + task.id
  await p.goto(url)
  const t = drawer(p).locator('.v3-timeline')
  await t.locator('.day-group li').first().waitFor()
  assert.equal(await t.locator('.day-group').count(), 3)
  assert.equal(await t.locator('time').first().textContent(), '11:20')
  assert.equal(await t.getByText('不应显示的评论').count(), 0)
  await t.getByText('最新在前').click()
  assert.equal(await t.locator('time').first().textContent(), '09:00')
  await t.getByText('进展', { exact: true }).click()
  assert.equal(await t.locator('time').count(), 2)
  await t.locator('.trail-tools').getByText('关键节点').click()
  assert.equal(await t.locator('time').count(), 1)
  await t.getByText(/完成节点 · 登录接口联调/).waitFor()
  await t.getByText('流程记录').click()
  assert.equal(await t.locator('time').count(), 7)
  await t.getByText('全部', { exact: true }).click()
  await t.getByText('最早在前').click()
  await t.locator('.trail-tools').scrollIntoViewIfNeeded()
  await p.setViewportSize({ width: 1440, height: 1650 })
  await t.screenshot({ path: '.local/timeline-example.png' })
  await p.setViewportSize({ width: 390, height: 844 })
  await p.reload()
  await t.locator('.day-group').first().waitFor()
  await drawer(p).screenshot({ path: '.local/timeline-mobile.png' })
  const box = await t.boundingBox()
  assert.ok(box.x >= 0 && box.x + box.width <= 390)
  assert.ok(await t.evaluate((e) => e.scrollWidth <= e.clientWidth))
  console.log('跨日时间轴、筛选排序、节点、撤回、窄屏 OK')
} finally {
  await browser.close()
}
