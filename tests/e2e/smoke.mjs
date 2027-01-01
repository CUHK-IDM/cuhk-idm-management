// V3 页面冒烟：首页按角色跳转、导航、看板五列、任务抽屉、各页面可打开、手机宽度、管理后台。
import { browser, session, base, api, seedTask, drawer, consoleUrl, restrict } from './browser.mjs'
import assert from 'node:assert/strict'
import fs from 'node:fs'

// 从总览创建，迭代更新，回到总览核对原记录和附件。
async function checkProjectEvent(p) {
  const id='联合验收会'+Date.now()
  const marker=p.locator('.event-row').filter({hasText:id})
  const row=p.locator('.event-detail').filter({hasText:id})
  const point=p.locator('.map article').filter({hasText:id})
  const modal=p.locator('.el-dialog:visible').first()
  const file={name:'验收纪要.md',mimeType:'text/markdown',buffer:Buffer.from('审核材料与待办 #1')}
  await p.goto(base+'overview')
  await p.locator('.gantt').waitFor()
  await p.getByText('添加事件',{exact:true}).click()
  await modal.locator('input').first().fill(id)
  await modal.locator('textarea').nth(0).fill('说明与跟进事项')
  await modal.locator('textarea').nth(1).fill('验收完成')
  await modal.locator('.photos input[type=file]').setInputFiles('.local/board.png')
  await modal.locator('.file-list input[type=file]').setInputFiles(file)
  await modal.getByText('保存展示').click()
  await marker.waitFor()
  assert(!(await marker.innerText()).includes('说明与跟进事项'))
  assert(!(await marker.innerText()).includes('验收完成'))
  await marker.click()
  await row.waitFor()
  await row.getByText('说明与跟进事项',{exact:true}).waitFor()
  await row.locator('img').first().evaluate(i=>i.decode())
  await row.locator('.filename').click()
  await p.getByText('审核材料与待办 #1').waitFor()
  await p.keyboard.press('Escape')
  const [download]=await Promise.all([p.waitForEvent('download'),row.getByText('下载',{exact:true}).click()])
  assert.equal(fs.readFileSync(await download.path(),'utf8'),'审核材料与待办 #1')
  await p.goto(base+'sprints')
  await point.waitFor()
  await point.locator('.filename').click()
  await p.getByText('审核材料与待办 #1').waitFor()
  await p.keyboard.press('Escape')
  await point.locator('.edit').click()
  assert.equal(await modal.locator('textarea').first().inputValue(),'说明与跟进事项')
  await modal.locator('textarea').first().fill('更新后的说明')
  await modal.getByText('标为今天完成').click()
  await modal.getByText('保存展示').click()
  await point.getByText('已完成',{exact:true}).waitFor()
  await p.goto(base+'overview')
  await marker.click()
  await row.getByText('更新后的说明').waitFor()
  assert.equal(await row.locator('.filename').count(),1)
  return id
}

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
  await a.getByText('任务完成度').first().waitFor()
  await a.locator('.gantt').waitFor()
  await checkBrand(a)
  assert(await a.locator('.gantt').getByText(taskName).count(), '甘特图显示任务')
  await a.screenshot({ path: '.local/overview.png', fullPage: true })
  const menu = (await a.locator('.left-menu .el-menu-item').allInnerTexts()).map((x) => x.trim())
  console.log('PM menu', menu.join(' / '))
  assert(!menu.includes('版本发布'))
  assert(!menu.includes('成果汇总'))
  for (const m of ['项目总览', '我的任务', '看板', '需求', '任务', '测试用例', '迭代', '项目资源', '知识库', '项目设置']) assert(menu.includes(m), m)

  // 看板五列，最后一列完整可见
  await a.goto(base + 'board')
  await a.locator('.col-head').first().waitFor()
  const cols = await a.locator('.col-head b').allInnerTexts()
  assert.deepEqual(cols, ['未开始', '执行中', '测试中', '待归档', '已完成'])
  const last = await a.locator('.col-head').last().boundingBox()
  assert(last.x + last.width <= 1440, '第五列需完整可见')
  await a.screenshot({ path: '.local/board.png' })

  // 点击卡片打开抽屉，地址带 ?task=，页面不重建
  await a.locator('.card').filter({ hasText: taskName }).first().click()
  await drawer(a).getByText('任务时间轴').waitFor()
  assert.equal(new URL(a.url()).searchParams.get('task'), task.id, a.url())
  await drawer(a).getByText('测试用例 (1)').waitFor()
  await drawer(a).getByRole('button', { name: '开始任务' }).waitFor()
  // Intercept the isolated browser's clipboard to check the task-specific payload.
  await a.evaluate(()=>Object.defineProperty(navigator,'clipboard',{configurable:true,value:{writeText:async text=>{window.testPrompt=text}}}))
  await drawer(a).getByText('复制 AI 提示词',{exact:true}).click()
  await a.waitForFunction(()=>!!window.testPrompt)
  const prompt = await a.evaluate(()=>window.testPrompt)
  const taskCode=await drawer(a).locator('.title .code').first().innerText()
  assert(prompt.includes('['+taskCode+']') && prompt.includes(taskName))
  assert(!prompt.includes('{{') && prompt.includes('develop') && prompt.includes('自动构建和发布'))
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
    ['cases', '新增测试用例'],
    ['sprints', 'Sprint 001'],
    ['releases', '迭代看板'],
    ['knowledge', '知识库'],
    ['teams', '按角色限制权限'],
    ['details', '项目信息']
  ]) {
    await a.goto(base + route)
    await a.getByText(label).first().waitFor()
    if (route === 'tasks') assert.equal(await a.getByRole('tab',{name:'成果汇总'}).count(),0)
    await a.waitForTimeout(300)
    await a.screenshot({ path: '.local/' + route.replace(/[/?=]/g, '-') + '.png' })
  }
  // 节点图文保存后再次加载，项目经理与成员的手册按各自权限呈现。
  await a.goto(base + 'releases')
  await a.waitForURL(base + 'sprints')
  const point = a.locator('.map .sprint').filter({hasText:'Sprint 001'}).first()
  await point.getByText('编辑',{exact:true}).click()
  const dialog = a.locator('.el-dialog:visible').last()
  await dialog.locator('textarea').fill('本轮交付成果示例')
  await dialog.locator('.photos input[type=file]').setInputFiles('.local/board.png')
  await dialog.getByPlaceholder('https://').fill('https://example.org/preview')
  await dialog.getByText('保存展示').click()
  await point.getByText('本轮交付成果示例').waitFor()
  await a.reload()
  await point.scrollIntoViewIfNeeded()
  await point.locator('.gallery img').first().waitFor()
  assert.equal(await point.locator('a').getAttribute('href'),'https://example.org/preview')
  await a.getByRole('button',{name:'帮助手册'}).click()
  await a.locator('.book h2').getByText('核心概念与关系').waitFor()
  await a.locator('.book nav').getByText('项目全流程',{exact:true}).click()
  await a.locator('.book .chain').getByText('拆分执行').click()
  await a.locator('.book h2').getByText('工作任务如何流转').waitFor()
  await a.locator('.book .chain').getByText('执行中',{exact:true}).click()
  await a.locator('.book .purpose').waitFor()
  await a.locator('.book .screen').waitFor()
  await a.locator('.book nav').getByText('迭代',{exact:true}).click()
  await a.locator('.book article').getByText('结束迭代',{exact:true}).waitFor()
  await a.getByText('在页面上学',{exact:true}).click()
  await a.locator('.el-tour').getByText('下一步').click()
  await a.keyboard.press('Escape')
  const eventName = await checkProjectEvent(a)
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
  await m.goto(base + 'sprints')
  await m.locator('.map article').first().waitFor()
  assert.equal(await m.locator('.point .edit').count(),0)
  await m.locator('.point').filter({hasText:eventName}).locator('.filename').click()
  await m.getByText('审核材料与待办 #1').waitFor()
  await m.keyboard.press('Escape')
  await m.locator('.reading').waitFor({state:'hidden'})
  await m.getByRole('button',{name:'帮助手册'}).click()
  await m.locator('.book article').waitFor()
  assert.equal(await m.locator('.book nav').getByText('需求',{exact:true}).count(),0)
  await m.locator('.book input').fill('评审设计')
  await m.locator('.book .el-empty').waitFor()
  await m.goto(base + 'board?task=' + task.id)
  await drawer(m).getByText('任务时间轴').waitFor()
  const box = await drawer(m).boundingBox()
  assert(box.width >= 380, '手机上抽屉全屏')
  await m.screenshot({ path: '.local/mobile-drawer.png' })
  console.log('Mobile 390 OK')

  const b = await session(0, true)
  await b.goto(consoleUrl + '/users')
  await checkBrand(b)
  assert.equal(await b.getByText('数据查询', {exact:true}).count(), 0)
  await b.getByText('批量导入').first().click()
  await b.getByText('下载模板').waitFor()
  await b.getByText('产品经理、开发或访客').first().waitFor()
  await b.locator('.el-dialog:visible .el-select').first().click()
  await b.getByRole('option',{name:'订单管理系统',exact:true}).click()
  await b.getByText('产品经理、开发、测试或访客').first().waitFor()
  console.log('admin OK')
} finally {
  await browser.close()
}
