// 创建一个「进行中」的演示项目，覆盖 V3 全部业务环节：账号与角色、三个迭代、需求设计与评审、
// 拆解任务、执行进展、阻塞、测试（含不通过）、归档、需求变更、版本发布。
// 全部通过业务接口完成，规则与权限由服务端校验，不直接写数据库。
//
// 用法（项目根目录）：node scripts/demo-project.mjs
//   DELIVERY_HOST            后端地址，默认 http://127.0.0.1:18080
//   DELIVERY_ADMIN           系统管理员账号，默认 deliveryadmin
//   DELIVERY_ADMIN_PASSWORD  系统管理员密码；不提供时在终端提示输入（不回显）
//   DEMO_PASSWORD            演示账号统一密码；不提供时随机生成
// 账号与密码写入 .local/demo-accounts.txt（仅本人可读）。同名账号已存在时整批失败，不会重复创建。
import fs from 'node:fs'
import { randomBytes } from 'node:crypto'
import { client } from '../tests/integration/client.mjs'

const host = process.env.DELIVERY_HOST || 'http://127.0.0.1:18080'
const adminName = process.env.DELIVERY_ADMIN || 'deliveryadmin'
const demoPassword = process.env.DEMO_PASSWORD || 'Demo-' + randomBytes(5).toString('hex')

async function hidden(question) {
  process.stdout.write(question)
  const stdin = process.stdin
  if (!stdin.isTTY) {
    let s = ''
    for await (const chunk of stdin) s += chunk
    return s.split(/\r?\n/)[0]
  }
  return new Promise((resolve) => {
    let s = ''
    stdin.setRawMode(true)
    stdin.resume()
    stdin.setEncoding('utf8')
    const on = (data) => {
      for (const ch of data) {
        if (ch === '\r' || ch === '\n') {
          stdin.setRawMode(false)
          stdin.pause()
          stdin.off('data', on)
          process.stdout.write('\n')
          return resolve(s)
        }
        if (ch === '\u0003') process.exit(130)
        if (ch === '\u007f' || ch === '\b') s = s.slice(0, -1)
        else s += ch
      }
    }
    stdin.on('data', on)
  })
}
let adminPassword = process.env.DELIVERY_ADMIN_PASSWORD
if (!adminPassword && process.env.DELIVERY_FIXTURE === 'isolated') adminPassword = JSON.parse(fs.readFileSync('.local/accounts.json'))[0].password
if (!adminPassword) adminPassword = await hidden(`系统管理员 ${adminName} 的密码：`)

// ---------- 时间 ----------
const at = (n, h = 18, m = 0) => {
  const d = new Date(Date.now() + n * 86400000)
  d.setHours(h, m, 0, 0)
  return d
}
const day = (n, h) => at(n, h).toISOString()
const ms = (n, h = 9) => at(n, h).getTime()
const ymd = (n) => {
  const d = at(n)
  return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0')
}
const step = (s) => console.log('· ' + s)

// ---------- 管理员：项目、小组、账号 ----------
const admin = client(host)
admin.user = await admin.login(adminName, adminPassword)
if (admin.user.mustChangePassword) throw Error('请先登录成员端修改系统管理员的临时密码，再运行本脚本')

const project = await admin.call('/projects', { name: '会员积分商城（演示）', code: 'MALL', description: '演示项目：门店会员小程序的积分商城与营销活动。所有人员与数据均为虚构。' })
const P = project.id
const root = '/projects/' + P
step('项目「会员积分商城（演示）」 ' + P)

const teams = (await admin.call(root + '/teams')).teams
const TEAM_NAMES = ['后端组', '前端组', '质量组']
for (let i = 0; i < 3; i++) await admin.call(root + '/teams/' + teams[i].id, { name: TEAM_NAMES[i] }, 'PUT')

const PEOPLE = [
  { key: 'zs', username: 'zhangsan', nickname: '张三', team: '后端组', roles: ['DEV'], title: '项目经理' },
  { key: 'ls', username: 'lisi', nickname: '李四', team: '前端组', roles: ['PRODUCT'], title: '产品经理' },
  { key: 'ww', username: 'wangwu', nickname: '王五', team: '后端组', roles: ['DEV'], title: '后端组长 / 开发' },
  { key: 'zl', username: 'zhaoliu', nickname: '赵六', team: '后端组', roles: ['DEV'], title: '后端开发' },
  { key: 'qq', username: 'qianqi', nickname: '钱七', team: '后端组', roles: ['DEV'], title: '后端开发' },
  { key: 'zj', username: 'zhoujiu', nickname: '周九', team: '前端组', roles: ['DEV'], title: '前端组长 / 开发' },
  { key: 'sb', username: 'sunba', nickname: '孙八', team: '前端组', roles: ['DEV'], title: '前端开发' },
  { key: 'wx', username: 'wushi', nickname: '吴十', team: '质量组', roles: ['TEST'], title: '测试' },
  { key: 'zf', username: 'zhengfang', nickname: '郑芳', team: '质量组', roles: ['TEST'], title: '测试' },
  { key: 'cc', username: 'chenchen', nickname: '陈晨', team: '', role: 'GUEST', roles: [], title: '访客（客户代表）' }
]
let created
try {
  created = await admin.call('/users/batch', { projectId: P, rows: PEOPLE.map(({ username, nickname, team, role, roles }) => ({ username, nickname, team, role, roles })) })
} catch (e) {
  await admin.call('/projects/' + P, undefined, 'DELETE').catch(() => {})
  throw Error('创建演示账号失败（可能已运行过本脚本）：' + e.message)
}
const U = {}
for (const person of PEOPLE) {
  const row = created.find((x) => x.username === person.username)
  const first = client(host)
  await first.login(person.username, row.password)
  await first.call('/users/my/pwd', { oldPassword: row.password, newPassword: demoPassword }, 'PUT')
  // 改密会使旧会话失效，用新的会话重新登录。
  const c = client(host)
  c.user = await c.login(person.username, demoPassword)
  U[person.key] = c
}
const { zs, ls, ww, zl, qq, zj, sb, wx, zf } = U
const id = (c) => c.user.id
step('10 个演示账号已建立并设置统一密码')

const people = await admin.call(root + '/people')
const memberOf = (c) => people.find((x) => String(x.user_id) === String(c.user.id)).member_id
async function setRoles(c, roles, teamIds) {
  const me = await admin.call(root + '/me')
  await admin.call(root + '/members/' + memberOf(c) + '/roles', { revision: me.settings.permission_revision, roles, teamIds }, 'PUT')
}
await setRoles(zs, ['PM'])
await setRoles(ww, ['LEAD', 'DEV'], [teams[0].id])
await setRoles(zj, ['LEAD', 'DEV'], [teams[1].id])
step('角色：张三 项目经理、李四 产品经理、王五/周九 组长、吴十/郑芳 测试、陈晨 访客')

// ---------- 迭代 ----------
const sprint = (name, goal, from, to) => zs.call('/sprints', { name, goal, startDate: ms(from), endDate: ms(to, 18), project: { id: P } })
const S1 = await sprint('迭代 1 · 会员基础', '会员可以注册登录，积分与等级规则上线', -23, -10)
const S2 = await sprint('迭代 2 · 积分商城', '会员可以用积分兑换商品，优惠券可发放与核销', -9, 4)
const S3 = await sprint('迭代 3 · 营销活动', '上线拼团、签到与生日礼包，提升复购', 5, 18)
step('迭代：已结束 / 进行中 / 未开始')

// ---------- 通用动作 ----------
const get = (c, t) => c.call('/tasks/' + t)
const rev = async (c, t) => (await get(c, t)).revision
const progress = (c, t, content) => c.call('/tasks/' + t + '/progress', { content })
const comment = (c, t, content) => c.call('/tasks/' + t + '/progress', { kind: 'COMMENT', content })
const addCases = async (c, t, list) => {
  for (const x of list) await c.call('/tasks/' + t + '/cases', x)
}
const complete = async (c, t, summary, tester, links = []) =>
  c.call('/tasks/' + t + '/complete', { revision: await rev(c, t), summary, links, testerId: id(tester) })
const startTest = async (c, t) => c.call('/tasks/' + t + '/test/start', { revision: await rev(c, t) })
const conclude = async (c, t, fail = {}) => {
  const task = await get(c, t)
  const results = task.current_round.case_snapshot.map((x, i) => (fail[i] ? { caseId: x.id, result: 'FAIL', actual: fail[i] } : { caseId: x.id, result: 'PASS' }))
  return c.call('/tasks/' + t + '/test/conclude', { revision: task.revision, results })
}
const archive = async (t, note) => zs.call('/tasks/' + t + '/archive', { revision: await rev(zs, t), note })
const caseOf = (name, steps, expected, importance = 'NORMAL', precondition) => ({ name, steps, expected, importance, precondition })

async function requirement(body, design, { approve = true, submit = true } = {}) {
  let r = await ls.call(root + '/requirements', { ownerId: id(ls), reviewerId: id(zs), source: '产品迭代', priority: 'NORMAL', designPublic: true, ...body })
  if (!design) return r
  r = await ls.call('/requirements/' + r.id + '/design', { revision: r.revision, content: design }, 'PUT')
  if (!submit) return r
  r = await ls.call('/requirements/' + r.id + '/design/submit', { revision: r.revision, content: design })
  if (approve) r = await zs.call('/requirements/' + r.id + '/design/approve', { revision: r.revision, note: '设计清晰，可以拆解' })
  return r
}
async function split(r, rows) {
  const res = await ls.call('/requirements/' + r.id + '/tasks/batch', { tasks: rows })
  return res.tasks.map((t) => t.id)
}
const row = (name, owner, start, due, criteria, more = {}) => ({ name, ownerId: id(owner), plannedStart: day(start, 9), dueTime: day(due), criteria, ...more })
/** 一次完整交付：开始 → 进展 → 确认完成 → 测试（可先失败一轮）→ 归档。 */
async function deliver(t, dev, tester, notes, failFirst) {
  await progress(dev, t, notes[0])
  if (notes[1]) await progress(dev, t, notes[1])
  await complete(dev, t, notes[2] || '已完成并自测通过', tester, ['https://git.example.com/mall/merge_requests/' + (100 + Math.floor(Math.random() * 300))])
  await startTest(tester, t)
  if (failFirst) {
    await conclude(tester, t, { 0: failFirst })
    await progress(dev, t, '已修复测试发现的问题：' + failFirst)
    await complete(dev, t, '修复后重新提交测试', tester)
    await startTest(tester, t)
  }
  await conclude(tester, t)
  await archive(t, '按验收标准交付')
}

const html = (...parts) => parts.join('')
const h = (t) => '<h3>' + t + '</h3>'
const ul = (...items) => '<ul>' + items.map((x) => '<li>' + x + '</li>').join('') + '</ul>'
const pp = (t) => '<p>' + t + '</p>'

// ======================= 迭代 1：已完成并发布 =======================
const R1 = await requirement(
  { name: '会员注册与手机号登录', sprintId: S1.id, designDue: day(-20), dueTime: day(-11), priority: 'CRITICAL', source: '客户沟通', description: pp('门店希望顾客扫码即可成为会员，用手机号验证码登录，不再填写复杂资料。') },
  html(h('目标'), pp('顾客 30 秒内完成注册并进入会员中心。'), h('流程'), ul('扫门店二维码进入小程序', '输入手机号获取验证码（60 秒内不可重复发送）', '验证通过后自动注册，首次登录赠送 100 积分'), h('验收标准'), ul('同一手机号只能注册一次', '验证码 5 分钟内有效、连续错误 5 次锁定 10 分钟'))
)
const [t11, t12, t13] = await split(R1, [
  row('会员表结构与数据迁移', ww, -20, -17, '迁移脚本在空库和历史数据上都能执行', { teamId: teams[0].id }),
  row('手机号验证码登录接口', zl, -19, -14, '验证码频控、有效期和锁定规则与设计一致', { teamId: teams[0].id, collaboratorIds: [id(ww)] }),
  row('注册与登录页面', sb, -18, -13, '页面在主流机型上显示正常，错误提示清晰', { teamId: teams[1].id })
])
await addCases(ls, t11, [caseOf('空库执行迁移', ['在空数据库执行迁移'], '表结构创建成功', 'CORE'), caseOf('历史数据迁移', ['导入旧会员数据', '执行迁移'], '会员数与积分余额一致', 'CORE')])
await addCases(ls, t12, [
  caseOf('验证码频控', ['获取验证码', '60 秒内再次获取'], '提示「请稍后再试」，不发送短信', 'CORE'),
  caseOf('验证码锁定', ['连续输错 5 次'], '账号锁定 10 分钟', 'CORE'),
  caseOf('首次登录送积分', ['新手机号登录'], '积分余额为 100')
])
await addCases(ls, t13, [caseOf('注册流程', ['扫码进入', '输入手机号和验证码'], '进入会员中心', 'CORE'), caseOf('小屏机型显示', ['在 iPhone SE 上打开登录页'], '按钮与输入框不重叠')])
await deliver(t11, ww, wx, ['完成会员、积分流水两张表设计', '迁移脚本已在测试库验证', '表结构与迁移脚本完成'])
await deliver(t12, zl, wx, ['接入短信网关，完成验证码发送', '补充频控与锁定逻辑', '登录接口完成，单元测试覆盖频控'], '60 秒内重复获取仍然发送了短信')
await deliver(t13, sb, zf, ['完成登录页静态页面', '联调登录接口', '注册登录页面完成'])
step('需求 1 已完成：3 项任务归档（登录接口经历一轮测试不通过）')

const R2 = await requirement(
  { name: '会员等级与积分规则', sprintId: S1.id, designDue: day(-19), dueTime: day(-10), priority: 'MAJOR', description: pp('消费 1 元积 1 分，按累计积分划分普通、银卡、金卡三个等级。') },
  html(h('积分规则'), ul('实付 1 元 = 1 积分，退款扣回', '积分有效期 12 个月'), h('等级'), ul('普通：0–999', '银卡：1000–4999，积分 1.2 倍', '金卡：5000 以上，积分 1.5 倍'))
)
const [t21, t22] = await split(R2, [
  row('积分规则引擎', qq, -17, -12, '消费、退款、等级倍率计算正确', { teamId: teams[0].id }),
  row('会员中心等级与积分展示', zj, -15, -11, '等级进度条与积分明细显示正确', { teamId: teams[1].id })
])
await addCases(ls, t21, [caseOf('金卡倍率', ['金卡会员消费 100 元'], '获得 150 积分', 'CORE'), caseOf('退款扣回', ['消费后全额退款'], '积分扣回')])
await addCases(ls, t22, [caseOf('等级进度', ['银卡会员进入会员中心'], '显示距金卡还差多少积分', 'CORE')])
await deliver(t21, qq, zf, ['完成积分计算规则', '处理退款扣回与有效期', '积分规则引擎完成'])
await deliver(t22, zj, wx, ['完成会员中心改版', '', '等级与积分展示完成'])
step('需求 2 已完成')

await zs.call('/sprints/' + S1.id + '/close', {})
let v10 = await zs.call(root + '/releases', {
  versionNo: 'v1.0.0',
  name: '会员基础上线',
  ownerId: id(zs),
  buildNo: 'mall-1.0.0+build.128',
  rollbackPlan: '回滚到上一版小程序包；数据库迁移为新增表，回滚无需处理数据。',
  risks: '短信网关高峰期可能延迟',
  notes: '会员注册登录、积分与等级规则。',
  issues: [R1.id, R2.id]
})
for (const [action, note] of [['approve'], ['ready'], ['publish', '生产环境发布成功，灰度 10% 后全量'], ['verify', '上线后核对注册、登录、积分发放正常']])
  v10 = await zs.call('/releases/' + v10.id + '/' + action, { revision: v10.revision, note })
step('迭代 1 已结束，版本 v1.0.0 已上线并验证')

// ======================= 迭代 2：进行中 =======================
const R3 = await requirement(
  { name: '积分兑换商城', sprintId: S2.id, designDue: day(-9), dueTime: day(4), priority: 'CRITICAL', source: '客户沟通', description: pp('会员可以用积分兑换门店商品，兑换后到店核销领取。') },
  html(h('页面'), ul('商城首页：分类、热门兑换、积分余额', '商品详情：所需积分、库存、兑换须知', '兑换记录：待领取、已领取、已过期'), h('规则'), ul('兑换时扣减积分并锁定库存，30 分钟未确认自动释放', '库存低于 10 件通知门店店长'))
)
const [t31, t32, t33, t34, t35] = await split(R3, [
  row('商品与库存接口', zl, -8, -3, '商品查询、库存锁定与释放正确', { teamId: teams[0].id }),
  row('兑换下单与积分扣减', qq, -7, 1, '并发兑换不超卖，积分扣减与流水一致', { teamId: teams[0].id, collaboratorIds: [id(zl)] }),
  row('商城首页与商品详情页', sb, -6, 2, '页面与设计稿一致，积分不足时按钮置灰', { teamId: teams[1].id }),
  row('兑换记录页', zj, -4, 3, '三种状态显示正确，可出示核销码', { teamId: teams[1].id }),
  row('库存预警通知', zl, -5, -1, '库存低于阈值时店长收到短信', { teamId: teams[0].id })
])
await addCases(ls, t31, [caseOf('库存锁定释放', ['下单不确认', '等待 30 分钟'], '库存自动释放', 'CORE')])
await addCases(ls, t32, [
  caseOf('并发兑换不超卖', ['库存 1 件', '两个会员同时兑换'], '只有一人兑换成功', 'CORE', '准备库存为 1 的商品'),
  caseOf('积分不足', ['积分 50 的会员兑换 100 积分商品'], '提示积分不足', 'CORE'),
  caseOf('积分流水', ['兑换成功后查看积分明细'], '出现一条扣减记录')
])
await addCases(ls, t33, [caseOf('首页展示', ['进入商城'], '显示分类、热门兑换和积分余额', 'CORE'), caseOf('积分不足置灰', ['积分不足时进入商品详情'], '兑换按钮置灰并提示'), caseOf('售罄展示', ['打开库存为 0 的商品'], '显示已兑完')])
await addCases(ls, t34, [caseOf('核销码展示', ['打开待领取记录'], '显示核销二维码', 'CORE')])
await addCases(ls, t35, [caseOf('低库存提醒', ['把库存调到 9 件'], '店长收到短信', 'CORE')])

await deliver(t31, zl, wx, ['完成商品查询接口', '完成库存锁定与超时释放', '商品与库存接口完成'])
// 兑换下单：测试通过，等待项目经理归档
await progress(qq, t32, '完成下单接口，使用数据库行锁防止超卖')
await progress(zl, t32, '协助：补充库存锁定接口的调用说明')
await progress(qq, t32, '压测 200 并发无超卖，准备提交测试')
await complete(qq, t32, '兑换下单完成，已做 200 并发压测', wx, ['https://git.example.com/mall/merge_requests/214'])
await startTest(wx, t32)
await conclude(wx, t32)
// 首页与详情页：测试中，已录入部分结果
await progress(sb, t33, '完成首页与分类切换')
await progress(sb, t33, '完成商品详情和售罄状态')
await complete(sb, t33, '首页与详情页完成，已适配小屏机型', zf)
let tt = await startTest(zf, t33)
await zf.call('/tasks/' + t33 + '/test/results', { revision: tt.revision, results: [{ caseId: tt.current_round.case_snapshot[0].id, result: 'PASS' }] }, 'PUT')
await comment(zf, t33, '售罄状态需要等运营配置一个 0 库存商品再测')
// 兑换记录页：已提交，等待测试
await progress(zj, t34, '完成列表与状态筛选')
await complete(zj, t34, '兑换记录页完成，核销码使用后端签名', wx)
// 库存预警：执行中，阻塞且已延期
await progress(zl, t35, '完成库存阈值检测定时任务')
await zl.call('/tasks/' + t35 + '/blockers', { reason: '短信服务商尚未开通「库存预警」模板，无法联调', helperId: id(zs), untilAt: day(2) })
step('需求 3 进行中：已归档、待归档、测试中、待测试、阻塞延期各一项')

const R4 = await requirement(
  { name: '优惠券发放与核销', sprintId: S2.id, designDue: day(-7), dueTime: day(4), priority: 'MAJOR', description: pp('运营可以创建满减券并发放给指定等级的会员，门店扫码核销。') },
  html(h('券类型'), ul('满减券：满 100 减 20', '折扣券：9 折，最高减 50'), h('核销'), ul('店员扫描会员出示的券码', '核销后不可撤销'))
)
const [t41, t42, t43] = await split(R4, [
  row('优惠券模板管理接口', ww, -5, 2, '模板增删改查与按等级发放正确', { teamId: teams[0].id }),
  row('门店核销扫码页', sb, 1, 4, '扫码核销成功率 100%，重复核销给出提示', { teamId: teams[1].id }),
  row('优惠券到期提醒', qq, 0, 4, '到期前 3 天推送提醒', { teamId: teams[0].id })
])
await addCases(ls, t41, [caseOf('按等级发放', ['选择金卡会员发放满减券'], '只有金卡会员收到', 'CORE'), caseOf('模板停用', ['停用模板'], '不能继续发放')])
await addCases(ls, t42, [caseOf('重复核销', ['核销同一张券两次'], '第二次提示已使用', 'CORE')])
// t43 故意不建用例：演示「缺测试用例」提醒
await progress(ww, t41, '完成券模板表设计与管理接口')
await complete(ww, t41, '模板管理接口完成', zf)
await startTest(zf, t41)
await conclude(zf, t41, { 0: '银卡会员也收到了只发给金卡的券' })
await progress(ww, t41, '定位到等级过滤条件写反，正在修复')
// 需求变更：核销需支持离线门店
let r4 = await zs.call('/requirements/' + R4.id)
r4 = await ls.call('/requirements/' + R4.id + '/change', { revision: r4.revision, reason: '部分门店网络不稳定，核销需支持离线模式' })
r4 = await ls.call('/requirements/' + R4.id + '/design/submit', {
  revision: r4.revision,
  content: html(h('券类型'), ul('满减券：满 100 减 20', '折扣券：9 折，最高减 50'), h('核销'), ul('店员扫描会员出示的券码', '核销后不可撤销', '<b>新增：</b>网络断开时先离线记录，恢复后自动同步，冲突以先核销者为准')),
  changeNote: '增加离线核销'
})
await zs.call('/requirements/' + R4.id + '/design/approve', { revision: r4.revision, note: '同意，离线核销放在本迭代' })
await ww.call('/tasks/' + t41 + '/design-checked', { revision: await rev(ww, t41) })
step('需求 4 进行中：一项测试不通过返工，设计变更待核对，一项缺测试用例')

await requirement(
  { name: '会员数据看板', sprintId: S2.id, designDue: day(-2), dueTime: day(4), priority: 'NORMAL', source: '项目需要', description: pp('店长查看会员增长、积分发放与兑换情况。') },
  html(h('指标'), ul('新增会员数（日/周）', '积分发放与消耗', '兑换 Top 10 商品'))
)
step('需求 5 设计已归档，等待拆解任务')

// 内部安排
const it1 = await ww.call(root + '/tasks', {
  name: '测试环境 HTTPS 证书更新',
  sprintId: S2.id,
  ownerId: id(ww),
  teamId: teams[0].id,
  plannedStart: day(-2, 9),
  dueTime: day(3),
  description: pp('测试环境证书将于下周到期，需要更新并验证小程序可正常访问。'),
  criteria: '证书有效期一年，小程序与管理端访问正常',
  milestones: [{ name: '申请证书', plannedDate: ymd(-1) }, { name: '部署与验证', plannedDate: ymd(2) }],
  cases: [caseOf('HTTPS 访问', ['用小程序访问测试环境'], '无证书告警', 'CORE')]
})
await progress(ww, it1.id, '证书已申请，等待签发')
const it2 = await zs.call(root + '/tasks', {
  name: '小程序版本审核材料准备',
  sprintId: S2.id,
  ownerId: id(zj),
  teamId: teams[1].id,
  plannedStart: day(2, 9),
  dueTime: day(4),
  description: pp('整理积分商城上线所需的隐私说明、截图与测试账号。'),
  criteria: '材料齐全，可直接提交平台审核',
  cases: [caseOf('材料核对', ['对照平台清单逐项检查'], '无缺项')]
})
step('内部安排：证书更新（含节点）、审核材料准备')

// ======================= 迭代 3：规划中 =======================
await requirement(
  { name: '拼团活动', sprintId: S3.id, designDue: day(3), dueTime: day(17), priority: 'MAJOR', source: '客户沟通', description: pp('3 人成团享受团购价，24 小时未成团自动退款。') },
  html(h('规则'), ul('团长发起，好友参团', '24 小时未成团自动退款并通知', '每人每个活动限参 1 次')),
  { approve: false }
)
let r7 = await requirement(
  { name: '每日签到有礼', sprintId: S3.id, designDue: day(5), dueTime: day(16), priority: 'NORMAL', description: pp('连续签到获得递增积分，提升日活。') },
  html(h('规则'), ul('每日签到 5 积分')),
  { approve: false }
)
r7 = await zs.call('/requirements/' + r7.id + '/design/reject', { revision: r7.revision, note: '请补充连续签到奖励梯度和断签规则' })
await ls.call('/requirements/' + r7.id + '/design', { revision: r7.revision, content: html(h('规则'), ul('每日签到 5 积分', '连续 7 天额外奖励 30 积分', '断签后从第 1 天重新计算')) }, 'PUT')
await requirement({ name: '生日礼包', sprintId: S3.id, designDue: day(8), dueTime: day(18), priority: 'LOW', description: pp('会员生日当月自动发放礼包券。') })
await zs.call(root + '/releases', { versionNo: 'v1.1.0', name: '积分商城上线', ownerId: id(zs), plannedAt: ymd(5) + 'T10:00:00', notes: '积分兑换商城、优惠券发放与核销。' })
step('迭代 3：拼团待评审、签到被打回修改中、生日礼包待设计；版本 v1.1.0 计划中')

// ---------- 开启按角色限制权限 ----------
const me = await zs.call(root + '/me')
if (!me.restricted) await zs.call(root + '/role-restriction', { revision: me.settings.permission_revision, enabled: true }, 'PUT')
step('已开启按角色限制权限')

// ---------- 输出账号 ----------
const lines = [
  '会员积分商城（演示）账号 · ' + new Date().toLocaleString('zh-CN'),
  '成员端：' + (process.env.DEMO_WEB || 'http://127.0.0.1:18081/login') + '    统一密码：' + demoPassword,
  '',
  ...PEOPLE.map((p) => p.nickname.padEnd(4, '　') + '  ' + p.username.padEnd(10) + '  ' + p.title)
]
if (process.env.DELIVERY_FIXTURE !== 'isolated') {
  fs.mkdirSync('.local', { recursive: true })
  fs.writeFileSync('.local/demo-accounts.txt', lines.join('\n') + '\n', { mode: 0o600 })
}
console.log('\n' + lines.join('\n'))
console.log('\n演示项目已创建' + (process.env.DELIVERY_FIXTURE !== 'isolated' ? '，账号已保存到 .local/demo-accounts.txt' : ''))
