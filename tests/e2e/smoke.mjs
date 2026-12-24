// V3 页面冒烟：首页按角色跳转、导航、看板五列、任务抽屉、各页面可打开、手机宽度、管理后台。
import { browser, session, base, api, seedTask, drawer, consoleUrl, restrict } from './browser.mjs'
import assert from 'node:assert/strict'
async function checkBrand(page) {
  const logo = page.locator('.layout-header img.idm-logo')
  await logo.waitFor()
  assert(await logo.evaluate(async (img) => {
    await img.decode()
    return img.currentSrc.endsWith('/idm-lab.svg') && img.naturalWidth > 0 &&
      Math.abs(img.clientWidth / img.clientHeight - img.naturalWidth / img.naturalHeight) < 0.05
  }), '实验室标志应能加载，并保持原始比例')
  const icon = await page.locator('link[rel=icon]').getAttribute('href')
  assert.match(icon, /idm-mark\.svg$/)
  assert.match((await page.request.get(new URL(icon, page.url()).href)).headers()['content-type'], /image\/svg/)
}

try {
  const pm = await api(0)
  await restrict(pm, true)
  const taskName = '浏览器冒烟任务' + Date.now()
  const task = await seedTask(pm, taskName)
  const a = await session()
  // 进入项目按角色跳转：项目经理到总览
  await a.goto(base)
  await a.waitForURL(/\/overview/)
  await a.getByText('迭代进度').first().waitFor()
  await a.locator('.gantt').waitFor()
  await checkBrand(a)
  assert(await a.locator('.gantt').getByText(taskName).count(), '甘特图显示任务')
  await a.screenshot({ path: '.local/overview.png', fullPage: true })
  const menu = (await a.locator('.left-menu .el-menu-item').allInnerTexts()).map((x) => x.trim())
  console.log('PM menu', menu.join(' / '))
  for (const m of ['项目总览', '我的任务', '看板', '需求', '任务', '测试用例', '成果汇总', '迭代', '版本发布', '知识库', '项目设置']) assert(menu.includes(m), m)

  // 看板五列，最后一列完整可见
  await a.goto(base + 'board')
  await a.locator('.col-head').first().waitFor()
  const cols = (await a.locator('.col-head').allInnerTexts()).map((x) => x.split(/\s/)[0])
  assert.deepEqual(cols, ['未开始', '执行中', '测试中', '待归档', '已归档'])
  const last = await a.locator('.col-head').last().boundingBox()
  assert(last.x + last.width <= 1440, '第五列需完整可见')
  await a.screenshot({ path: '.local/board.png' })

  // 点击卡片打开抽屉，地址带 ?task=，页面不重建
  await a.locator('.card').filter({ hasText: taskName }).first().click()
  await drawer(a).getByText('任务时间轴').waitFor()
  assert.equal(new URL(a.url()).searchParams.get('task'), task.id, a.url())
  await drawer(a).getByText('测试用例 (1)').waitFor()
  await drawer(a).getByRole('button', { name: '开始任务' }).waitFor()
  await a.screenshot({ path: '.local/drawer.png' })
  // 通过导航关闭抽屉（不受抽屉内 dialog overlay 干扰）
  const urlWithout = new URL(a.url())
  urlWithout.searchParams.delete('task')
  urlWithout.searchParams.delete('intent')
  await a.goto(urlWithout.toString())
  await drawer(a).waitFor({ state: 'hidden' })
  assert(!new URL(a.url()).searchParams.get('task'), '关闭抽屉后移除 ?task=')

  for (const [route, label] of [
    ['my', '我的任务'],
    ['requirements', '新建需求'],
    ['tasks', '新建任务'],
    ['outputs', '全部完成人'],
    ['cases', '新增测试用例'],
    ['sprints', 'Sprint 001'],
    ['releases', '版本发布'],
    ['knowledge', '知识库'],
    ['teams', '按角色限制权限'],
    ['details', '项目信息']
  ]) {
    await a.goto(base + route)
    if (route === 'outputs') await a.getByRole('heading',{name:'成果汇总'}).waitFor()
    else await a.getByText(label).first().waitFor()
    if (route === 'tasks') assert.equal(await a.getByRole('tab',{name:'成果汇总'}).count(),0)
    await a.waitForTimeout(300)
    await a.screenshot({ path: '.local/' + route.replace(/[/?=]/g, '-') + '.png' })
  }
  // 旧地址跳转
  await a.goto(base + 'boards')
  await a.waitForURL(/\/board(\?|$)/)
  await a.goto(base + 'test/plans')
  await a.waitForURL(base+'cases')
  await a.goto(base+'tasks?view=cases')
  await a.waitForURL(base+'cases')
  await a.goto(base + 'work/mine')
  await a.waitForURL(/\/my$/)
  console.log('PM pages and legacy redirects OK')

  // 通知铃铛
  await a.locator('.notice').click()
  await a.locator('.v3-notice-pop').getByText('通知').first().waitFor()
  await a.keyboard.press('Escape')

  // 手机宽度：看板可横向滚动，抽屉全屏
  const m = await session(1, false, { width: 390, height: 844 })
  await m.goto(base)
  await m.waitForURL(/\/my$/)
  await m.getByText('我的任务').first().waitFor()
  await m.goto(base + 'board?task=' + task.id)
  await drawer(m).getByText('任务时间轴').waitFor()
  const box = await drawer(m).boundingBox()
  assert(box.width >= 380, '手机上抽屉全屏')
  await m.screenshot({ path: '.local/mobile-drawer.png' })
  console.log('Mobile 390 OK')

  const b = await session(0, true)
  await b.goto(consoleUrl + '/users')
  await checkBrand(b)
  await b.getByText('批量导入').first().click()
  await b.getByText('下载模板').waitFor()
  await b.getByText('产品经理、开发、测试或访客').first().waitFor()
  console.log('admin OK')
} finally {
  await browser.close()
}
