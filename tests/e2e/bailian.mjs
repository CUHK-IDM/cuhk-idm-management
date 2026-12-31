import assert from 'node:assert/strict'
import { session, browser, web, api } from './browser.mjs'

assert.equal(process.env.DELIVERY_FIXTURE, 'isolated')
try {
  const manager = await api()
  const options = await manager.call('/developer/v1/personal-tokens/options')
  const target = options.find(p => p.code === 'MGL')
  assert(target?.scopes.includes('startup:read'))
  const page = await session(0)
  await page.context().grantPermissions(['clipboard-read','clipboard-write'], { origin: web })
  const path = '/projects/' + target.id
  await page.goto(web + path + '/resources')
  await page.getByText('提交与部署', { exact: true }).first().click()
  const launch = page.locator('.code-prompts')
  const link = launch.getByRole('link', {name:'下载百炼配置'})
  await link.waitFor()
  assert.equal(await link.getAttribute('href'), '/api' + path + '/knowledge/startup/bailian')
  await launch.getByText('复制本地启动提示词').click()
  await page.getByText('已复制本地启动提示词').waitFor()
  const text = await page.evaluate(() => navigator.clipboard.readText())
  assert(text.includes('/api/developer/v1' + path + '/startup/bailian'))
  assert(text.includes('05 部署运维') && text.includes('startup:read'))
  assert(!/mgp_|demo-only-|DASHSCOPE_API_KEY=/.test(text))
  await launch.getByText('提交与正式上线').click()
  await link.waitFor({state:'hidden'})
  console.log('MGL 启动提示词、动态项目地址、配置下载入口及场景切换 OK')
} finally {
  await browser.close()
}
