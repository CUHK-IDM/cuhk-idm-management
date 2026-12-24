// Optional network test. Run only with the isolated test fixture and GitHub.com connectivity.
import { api, root, seedTask, browser, restrict, session, base } from './browser.mjs'
import assert from 'node:assert/strict'
assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  const pm = await api(0),
    dev = await api(1)
  await restrict(pm, true)
  const repo = 'xiafanzeng/frontmind-cuhk-management'
  const sha = 'babe546e463a0d11e5bf43e088224974b68ec72d'
  const path = root + '/github/repositories'
  const t = await seedTask(pm, 'GitHub 关联验证', 1)
  await dev.call('/tasks/' + t.id + '/start', { revision: t.revision })
  const url = 'https://github.com/' + repo + '/commit/'
  const saved = await dev.call('/tasks/' + t.id + '/progress', {
    content: '提交本次修改',
    outputs: [{ url: url + sha }]
  })
  await dev.call('/tasks/' + t.id + '/progress', {
    content: '短 SHA 去重', outputs: [{ url: url + sha.slice(0, 8) + '#files' }]
  }, 'POST', 422)
  const query = root + '/github/commits?task=' + t.id
  await dev.call(path, { repository: repo }, 'POST', 403)
  await pm.call(path, { repository: 'https://other.example/owner/repo' }, 'POST', 422)
  const page = await session(0)
  await page.goto(base + 'details')
  await page.getByRole('button', { name: '关联 GitHub 仓库' }).click()
  if (!(await pm.call(path)).length) {
    assert.deepEqual(await dev.call(query), {})
    await page.getByPlaceholder('owner/repo').fill(repo)
    const response = page.waitForResponse((r) => r.url().endsWith(path) && r.request().method() === 'POST')
    await page.getByRole('button', { name: '关联', exact: true }).click()
    const result = await response
    if (!result.ok()) throw Error((await result.text()).slice(0, 250))
  }
  const [binding] = await pm.call(path)
  assert.equal(binding.repo, repo)
  await page.keyboard.press('Escape')
  console.log('GitHub public binding OK')
  for (let i = 0; i < 16; i++) {
    const info = await dev.call(query)
    console.log(Object.values(info).map((x) => x.state))
    if (Object.values(info).length === 1 && Object.values(info).every((x) => x.commit?.sha === sha)) {
      const item = info[saved.outputs[0].id].commit
      assert.equal(saved.outputs[0].author_id, String(dev.user.id))
      assert.equal(item.additions + item.deletions, item.total)
      assert(!('email' in item || 'files' in item))
      console.log('SHA, author, statistics OK', item.sha, item.date, item.total)
      break
    }
    await new Promise((r) => setTimeout(r, 2100))
    if (i === 15) throw Error('GitHub enrichment timeout')
  }
  await page.locator('.commit .subject').first().waitFor()
  await page.getByPlaceholder('任务、节点').fill('Merge remote-tracking')
  await page.locator('.commit .stats').first().waitFor()
  const member = await session(1)
  await member.goto(base + 'tasks?task=' + t.id)
  await member.locator('.commit .subject:visible').first().waitFor()
  // A new submission after the binding must update the open drawer without reloading.
  const next = 'fdefe35283e47b2a34f81fb8e1846c6fe4acc609'
  const d = member.locator('.v3-task-drawer')
  await d.getByPlaceholder('今天完成了什么、遇到什么问题、下一步做什么').fill('补充修复')
  await d.getByRole('button', { name: '添加成果链接' }).click()
  await d.getByPlaceholder('粘贴 GitHub').fill(url + next)
  await d.getByRole('button', { name: '提交进展' }).click()
  await d
    .locator('.commit a[title="' + next + '"]:visible')
    .first()
    .waitFor({ timeout: 45000 })
  console.log('New link auto-enriched in the open timeline')
  await dev.call(path + '/' + binding.id, undefined, 'DELETE', 403)
  await pm.call(path + '/' + binding.id, undefined, 'DELETE')
  assert.deepEqual(await dev.call(query), {})
  assert.equal((await dev.call('/tasks/' + t.id)).outputs.length, 2)
  await member.locator('.commit').first().waitFor({ state: 'detached' })
  console.log('Summary, timeline, unbind, original links OK')
} finally {
  await browser.close()
}
