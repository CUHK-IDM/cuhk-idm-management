import { describe, it, expect } from 'vitest'
import { timeline } from '../../gogoscrum-web-client/src/v3/milestones.js'
import { helpTopics } from '../../gogoscrum-web-client/src/v3/help.js'

describe('迭代看板', () => {
  it('按实际日重排，保留原计划及同编号的独立展示', () => {
    const rows = timeline({
      today: '2027-01-11',
      nodes: [
        { kind: 'MEETING', id: '1', sprint_id: '1', plan_day: '2027-01-10' },
        {
          kind: 'SPRINT',
          id: '1',
          name: 'V1',
          actual_day: '2027-01-09',
          plan_day: '2027-01-12',
          total: 3,
          finished: 2
        },
        { kind: 'SPRINT', id: '2', total: 0, finished: 0 }
      ],
      stories: [
        { event_id: '1', sprint_id: null, photo_ids: '11,12' },
        { sprint_id: '1', summary: '已上线' }
      ]
    })
    expect(rows.map((x) => x.key)).toEqual(['s1', 'e1', 's2'])
    expect(rows[0]).toMatchObject({
      percent: 67,
      state: '已完成',
      summary: '已上线',
      photos: [],
      plan_day: '2027-01-12'
    })
    expect(rows[1]).toMatchObject({ sprint_id: '1', related: 'V1', state: '待确认', photos: ['11', '12'] })
    expect(rows[2]).toMatchObject({ percent: 0, state: '待排期' })
  })
  it('相同日期事件排在迭代前，进度达到百分百不擅自结束迭代', () => {
    const rows = timeline({
      today: '2027-01-11',
      nodes: [
        { kind: 'SPRINT', id: '2', start_day: '2027-01-01', plan_day: '2027-01-11', total: 2, finished: 2 },
        { kind: 'REVIEW', id: '3', plan_day: '2027-01-11' }
      ],
      stories: []
    })
    expect(rows.map((x) => x.state)).toEqual(['今天', '进行中'])
  })
})
describe('手册的可见范围', () => {
  const member = { roles: ['DEV'], menus: ['my', 'tasks', 'sprints', 'cases', 'outputs'], can: { formal: true } }
  const words = (scope, add = false) => JSON.stringify(helpTopics(scope, add))
  it('资源说明按管理权限、令牌权限和测试流程展示', () => {
    const common = {roles:['DEV'], menus:['board','tasks','resources'],can:{formal:true},developer:[]}
    expect(words(common)).toContain('查阅技术选型')
    expect(words(common)).toContain('会议纪要同步')
    expect(words(common)).not.toMatch(/导入 Excel|保存技术环境|technology:|测试用例|公示给成员/)
    const read = {...common, can:{formal:true,developer:true}}
    expect(words(read)).toContain('technology:read')
    expect(words(read)).not.toMatch(/technology:write|导入 Excel|新增模块|测试用例/)
    const manage = {...read,roles:['PM'],can:{...read.can,manageSettings:true,pm:true}}
    expect(words(manage)).toMatch(/technology:write/)
    expect(words(manage)).toContain('确认导入并保存')
    expect(words(manage)).not.toMatch(/测试用例|编辑提示词|保存为待采购草稿/)
    expect(words({...manage,menus:[...manage.menus,'cases']})).toContain('测试用例')
  })
  it('关闭测试和成员接口后，成员手册只讲手动交付，流程图链接仍可访问', () => {
    for (const menus of [['board', 'tasks', 'knowledge'], ['my','board','tasks','sprints','discussions','resources','knowledge']]) {
      const topics = helpTopics({ ...member, menus, participates: true, tests: true }, true)
      expect(JSON.stringify(topics)).not.toMatch(/测试用例|指定测试人|提交测试|提测|待归档|开发者令牌|自动录入提示词/)
      const ids = topics.map(t=>t.id)
      for (const topic of topics) {
        for (const link of [...topic.links, ...topic.flow.map(n=>n[2]), ...topic.backs.map(n=>n[2]), ...topic.steps.map(s=>s[3])].filter(Boolean))
          expect(ids).toContain(link)
      }
    }
  })
  it('访客没有操作教程，参与任务后才展示进展、自测或用例操作', () => {
    const guest = words({ roles: ['GUEST'], menus: ['board', 'tasks', 'cases', 'knowledge'], can: {} })
    expect(guest).not.toMatch(/添加展示|提交进展|维护资料|新增测试用例|提交结果|需求|我的任务|项目设置/)
    expect(words(member)).not.toMatch(/提交进展|执行测试|新增测试用例|评审设计|验收归档/)
    const active = words({ ...member, participates: true, tests: true }, true)
    for (const step of ['提交进展', '执行测试', '新增测试用例']) expect(active).toContain(step)
  })
  it('流程图和模块操作按目录串联，不跳到无权限的模块', () => {
    for (const menus of [
      ['board', 'tasks', 'cases', 'discussions', 'knowledge'],
      [...member.menus, 'board', 'discussions', 'knowledge'],
      [...member.menus, 'board', 'requirements', 'overview', 'settings']
    ]) {
      const topics = helpTopics({ ...member, menus })
      const ids = topics.map(t => t.id)
      expect(ids.slice(0,2)).toEqual(['terms','start'])
      expect(topics[1].steps.length).toBeGreaterThanOrEqual(9)
      expect(JSON.stringify(topics.slice(0,2))).not.toMatch(/积分|兑换|余额/)
      for(const module of topics.filter(t=>t.path)) expect(module.purpose).toHaveLength(2)
      expect(ids.includes('reqFlow')).toBe(menus.includes('requirements'))
      expect(ids.includes('iterationFlow')).toBe(menus.includes('sprints'))
      for (const topic of topics) {
        if (topic.path) expect(topic.map).toHaveLength(3)
        else expect(topic.flow.length).toBeGreaterThan(0)
        for (const link of [...topic.links, ...topic.flow.map(n=>n[2]), ...topic.backs.map(n=>n[2]), ...topic.steps.map(s=>s[3]).filter(Boolean)]) {
          expect(ids).toContain(link)
        }
      }
    }
  })
  it('助理仅具备事件和展示说明，项目经理具备迭代管理及评审说明', () => {
    const assistant = words({ ...member, roles: ['ASSISTANT'], can: { formal: true, curateMilestones: true } })
    expect(assistant).toContain('补充节点展示')
    expect(assistant).not.toMatch(/结束迭代|规划迭代|评审设计|验收归档|项目设置/)
    const pm = words({
      ...member,
      roles: ['PM'],
      menus: [...member.menus, 'settings', 'requirements'],
      reviews: true,
      can: { pm: true, manageSprints: true, curateMilestones: true }
    })
    for (const step of ['结束迭代', '规划迭代', '评审设计', '验收归档', '项目设置']) expect(pm).toContain(step)
  })
})
