// Requires an isolated API with the test-only github-fixture Spring profile.
import assert from 'node:assert/strict'
import { createHmac, randomUUID } from 'node:crypto'
import { api, root, seedTask, browser, restrict, session, base, users } from './browser.mjs'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
assert.equal(process.env.DELIVERY_HOST, 'http://127.0.0.1:18090')
const gh = root + '/github'
try {
  const pm = await api(0),
    dev = await api(1),
    qa = await api(2)
  await restrict(pm, true)
  const identities = gh + '/identities'
  await dev.call(identities, undefined, 'GET', 403)
  const priorQa = (await pm.call(identities)).find((x) => x.user_id === String(qa.user.id))
  if (priorQa) await pm.call(identities + '/' + qa.user.id + '?previousId=' + priorQa.github_id, undefined, 'DELETE')
  const prev = (await pm.call(identities)).find((x) => x.user_id === String(dev.user.id))
  await pm.call(
    identities + '/' + dev.user.id,
    { login: 'https://github.com/fixture-dev', previousId: prev?.github_id },
    'PUT'
  )
  await pm.call(identities + '/' + qa.user.id, { login: 'fixture-dev' }, 'PUT', 422)
  for (const [login, expected] of [
    ['demo--user', '连字符'],
    ['https://github.com/dev/repo', '仓库'],
    ['fixture-org', '组织'],
    ['fixture-missing', '未找到']
  ]) {
    const error = await pm.call(identities + '/' + qa.user.id, { login }, 'PUT', 422)
    assert(error.message.includes(expected))
  }
  const repo = 'acme/sample',
    repos = gh + '/repositories'
  const old = (await pm.call(repos)).find((r) => r.repo === repo)
  if (old) await pm.call(repos + '/' + old.id, undefined, 'DELETE')
  await pm.call(repos, { repository: repo })
  const binding = (await pm.call(repos)).find((r) => r.repo === repo)
  const url = repos + '/' + binding.id
  await dev.call(url + '/feed', { branch: 'develop' }, 'PUT', 403)
  const { secret } = await pm.call(url + '/feed', { branch: 'develop', polling: true }, 'PUT')
  assert(!JSON.stringify(await pm.call(repos)).includes(secret))
  const t = await seedTask(pm, '自动归集提交', 1)
  const t2 = await seedTask(pm, '修正提交归属', 1)
  const sha = String(t.code.split('-').at(-1)).padStart(6, '0').padEnd(40, 'a')
  const ref = 'refs/heads/develop'
  const replay = randomUUID()
  async function push(branch, key = secret, delivery = randomUUID()) {
    const body = JSON.stringify({
      repository: { id: 1234, full_name: repo },
      sender: { id: 678 },
      ref: branch,
      commits: [{ id: sha }, { id: 'f'.repeat(40) }, { id: 'c'.repeat(40) }]
    })
    const response = await fetch(process.env.DELIVERY_HOST + '/hooks/github/' + binding.id, {
      method: 'POST',
      body,
      headers: {
        'Content-Type': 'application/json',
        'X-GitHub-Event': 'push',
        'X-GitHub-Delivery': delivery,
        'X-Hub-Signature-256': 'sha256=' + createHmac('sha256', key).update(body).digest('hex')
      }
    })
    assert.equal(response.status, key === secret ? 200 : 403)
    return response.ok ? response.json() : null
  }
  await push(ref, 'invalid')
  assert((await push('refs/heads/other')).ignored)
  assert.equal((await push(ref, secret, replay)).queued, 3)
  assert((await push(ref, secret, replay)).duplicate)
  assert.equal((await push(ref)).queued, 0)
  console.log('签名拒绝、分支过滤、投递与 SHA 去重 OK')
  const inbox = gh + '/captures'
  async function waitForResult(client, count) {
    for (let i = 0; i < 35; i++) {
      const result = await client.call(inbox)
      if (result.items.length === count) return result.items
      await new Promise((resolve) => setTimeout(resolve, 700))
    }
    throw Error('capture timeout')
  }
  const items = await waitForResult(dev, 2)
  const linked = items.find((x) => x.sha === sha),
    pending = items.find((x) => x.state === 'PENDING')
  assert.equal(linked.issue_id, t.id)
  assert.equal(linked.state, 'LINKED')
  assert.equal((await qa.call(inbox)).items.length, 0)
  const project = await pm.call(inbox + '?manage=true')
  assert(project.items.some((x) => x.state === 'UNKNOWN'))
  assert.equal(project.projectUnlinkedCount, 2)
  const personal = await pm.call(inbox + '?unbound=true')
  assert.equal(personal.projectUnlinkedCount, 2)
  assert(personal.items.every(row => row.state === 'UNKNOWN'))
  assert.equal((await qa.call(inbox + '?unbound=true')).projectUnlinkedCount, 0)
  const task = await dev.call('/tasks/' + t.id)
  assert.equal(task.status, 'TODO')
  assert.equal(task.outputs.length, 1)
  assert.equal(task.outputs[0].author_id, String(dev.user.id))
  assert((await dev.call('/tasks/' + t.id + '/timeline')).some((x) => x.kind === 'GITHUB'))
  assert((await qa.call(root + '/output-feed')).outputs.some((x) => x.id === task.outputs[0].id))
  const claim = { revision: pending.revision, action: 'LINK', taskId: t.id }
  await qa.call(inbox + '/' + pending.id, claim, 'POST', 403)
  await dev.call(inbox + '/' + pending.id, claim)
  await dev.call(inbox + '/' + pending.id, claim, 'POST', 409)
  assert.equal((await pm.call(inbox + '?unbound=true')).projectUnlinkedCount, 1)
  const claimed = (await dev.call(inbox)).items.find((x) => x.id === pending.id)
  await dev.call(inbox + '/' + pending.id, {
    ...claim,
    taskId: t2.id,
    revision: claimed.revision,
    reason: '原任务编号录错'
  })
  assert.equal((await dev.call('/tasks/' + t.id)).outputs.length, 1)
  assert.equal((await dev.call('/tasks/' + t2.id)).outputs.length, 1)
  const pool = await qa.call(inbox + '?unbound=true')
  assert(pool.items.every(row => row.state === 'UNKNOWN'))
  const unbound = pool.items.find(row => row.commit.login === 'fixture-test')
  await qa.call(inbox + '/' + unbound.id + '/claim', {})
  const request = (await pm.call(inbox)).requests.find(row => row.user_id === String(qa.user.id))
  assert.equal(request.login, 'fixture-test')
  assert.equal((await qa.call(inbox)).bound, false)
  assert.equal((await dev.call(inbox)).requests.length, 0)
  const confirm = { login: request.login, requestId: request.id }
  await qa.call(identities + '/' + qa.user.id, confirm, 'PUT', 403)
  await pm.call(identities + '/' + qa.user.id, confirm, 'PUT')
  assert(!(await pm.call(inbox)).requests.some(r => r.id === request.id))
  const unmatched = (await waitForResult(qa, 1))[0]
  assert.equal(unmatched.state, 'PENDING')
  await qa.call(inbox + '/' + unmatched.id, { action: 'IGNORE', revision: unmatched.revision })
  assert.equal((await pm.call(inbox + '?manage=true')).projectUnlinkedCount, 0)
  const ignored = (await qa.call(inbox)).items.find(row => row.id === unmatched.id)
  await qa.call(inbox + '/' + ignored.id, { action: 'RESTORE', revision: ignored.revision })
  assert.equal((await pm.call(inbox + '?unbound=true')).projectUnlinkedCount, 1)
  assert.equal((await pm.call(url + '/backfill', {})).added, 1)
  assert.equal((await pm.call(url + '/backfill', {})).added, 0)
  assert((await pm.call(repos)).find((r) => r.id === binding.id).last_poll)
  console.log('自动匹配、待认领隔离、绑定后重试、更正、定时起点与补采 OK')
  const page = await session(0)
  await page.goto(base + 'teams')
  await page.getByText('@fixture-dev', { exact: true }).first().waitFor()
  await page.getByText('@fixture-dev', { exact: true }).first().click()
  const modal = page.locator('.el-dialog').filter({ hasText: '绑定 GitHub 账号' })
  const input = modal.getByPlaceholder('用户名或 https://github.com/用户名')
  const submit = modal.getByRole('button', { name: '确认归属并绑定' })
  await input.fill('u@example.org')
  await modal.getByText(/不要填写邮箱/).waitFor()
  await input.fill('fixture-org')
  await submit.click()
  await modal.getByText(/请勿绑定组织/).waitFor()
  await input.fill('@fixture-dev')
  await submit.click()
  await page.getByText(/的 GitHub 账号已核验并绑定/).waitFor()
  await page.goto(base + 'github')
  const badge = page.locator('.project-captures .unlinked-count')
  await badge.waitFor()
  assert(Number(await badge.innerText()) >= 1)
  await page.getByText('项目提交', { exact: true }).click()
  const search = page.getByPlaceholder('提交说明、SHA、成员或任务')
  await search.fill('no-match-' + randomUUID())
  await page.getByText('暂无匹配的提交').waitFor()
  assert.equal(Number(await badge.innerText()), (await pm.call(inbox + '?manage=true')).projectUnlinkedCount)
  await search.clear()
  await page.getByText('自动归集提交', { exact: false }).first().waitFor()
  // 模拟上个账号的请求在新用户进入项目后才返回 401。
  let release
  const held = new Promise(resolve => { release = resolve })
  await page.route('**/github/captures?*', async route => {
    await held
    await route.fulfill({status:401,json:{}})
  }, {times:1})
  const loading = page.waitForRequest(r => r.url().includes('/github/captures?'))
  await page.getByRole('button',{name:'刷新', exact:true}).click()
  await loading
  await page.locator('.current-user-info').click()
  await page.getByText('退出登录', { exact: true }).click()
  await page.locator('a[href="/login"]').first().click()
  await page.locator('.login-form input').first().waitFor()
  await page.getByText('版权所有 © IDM实验室').waitFor()
  await page.route('**/projects/*/me', async (r) => {
    await new Promise((resolve) => setTimeout(resolve, 500))
    await r.continue()
  })
  await page.locator('.login-form input').first().fill(users[1].username)
  await page.locator('.login-form input[type=password]').fill(users[1].password)
  await page.locator('.btn-login').click()
  await page.locator('.left-menu').waitFor()
  release()
  for (let i = 0; i < 14; i++) {
    assert(!/项目总览|需求|项目设置/.test(await page.locator('.left-menu').innerText()))
    await page.waitForTimeout(100)
  }
  await page.goto(base + 'github')
  await page.getByText('自动归集提交', { exact: false }).first().waitFor()
  await page.getByText('自动归集提交', { exact: false }).first().click()
  await page.locator('.v3-task-drawer').getByText('关联 GitHub 提交', { exact: false }).first().waitFor()
  console.log('成员绑定列、切换账号、IDM 页脚、认领列表和任务时间轴 OK')
} finally {
  await browser.close()
}
