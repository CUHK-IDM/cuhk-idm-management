import { branchTree } from '../../gogoscrum-web-client/src/v3/resourceOptions'
import { describe, it, expect } from 'vitest'
import {
  empty,
  makeCard,
  normalizeResource,
  regions,
  images,
  calculate,
  adopt,
  issues,
  selectSku,
  progress,
  procurement,
  toCsv,
  aiText
} from '../../gogoscrum-web-client/src/v3/resources.js'
describe('项目资源', () => {
  it('服务器公网 IP 默认隐藏，项目入口仅提供账号获取方式', () => {
    expect(makeCard('服务器公网 IP').visible).toBe(false)
    const fields = makeCard('项目访问地址').fields.map(f => f.label)
    expect(fields).toEqual(['项目访问地址', '管理后台地址', '访问方式', '账号获取方式'])
  })
  it('兼容旧域名及明确的月预算，年预算单位固定', () => {
    const { demand: d } = normalizeResource({
      demand: {
        slug: 'mall',
        root: 'example.org',
        budget: '500 元/月',
        on: { domain: true }
      }
    })
    expect(d.domainName).toBe('mall.example.org')
    expect(calculate(d)[1].budget).toBe('6000 元/年')
    d.domainName = 'https://example.org/'
    expect(issues(d, [])).toHaveLength(1)
    expect(regions.find((r) => r[1] === 'cn-hongkong')[2]).toBe('BCD')
    expect(images('ARM').some((x) => x.includes('Windows'))).toBe(false)
  })
  it('三档独立核算，未启用的服务不产生费用或参数错误', () => {
    const { demand: d } = empty()
    d.sec = 0
    d.hit = 120
    d.db = 1000
    const plans = calculate(d)
    expect(plans.map((x) => x.name)).toEqual(['经济方案', '推荐方案', '扩展方案'])
    expect(plans.map((x) => x.bw)).toEqual([5, 5, 8])
    expect(plans[1].rows.map((r) => r.type)).toEqual(['主机', '公网'])
    expect(plans[2].count).toBe(2)
    d.on.download = true
    expect(issues(d, []).length).toBeGreaterThan(0)
  })
  it('视频、下载、数据盘、CDN 与 OSS 的计量边界', () => {
    const { demand: d } = empty()
    d.on = { video: true, download: true, data: true }
    const run = () => calculate(d)[1]
    expect(run()).toMatchObject({
      bw: 115,
      disk: 130,
      sku: { name: 'ecs.g8i.large' }
    })
    d.path = 'CDN 回源主机'
    expect(run()).toMatchObject({ bw: 25, cold: 115 })
    d.path = 'OSS 直出'
    expect(calculate(d)).toEqual([])
    d.on.oss = true
    expect(run().bw).toBe(15)
    d.on.video = false
    d.on.oss = false
    expect(run().bw).toBe(15)
  })
  it('仅同机服务计入工作集，拒绝架构或规格不匹配', () => {
    const { demand: d } = empty()
    const a = { name: 'Redis', mem: 3, cpu: 2, mode: '同机' }
    expect(calculate(d, [a])[1].cpu).toBe(5)
    expect(calculate(d, [{ ...a, mode: '云托管' }])[1].cpu).toBe(2)
    expect(selectSku(20, 80)).toBeUndefined()
    d.arch = 'ARM'
    expect(calculate(d)[1].sku).toBeNull()
  })
  it('确认后生成待采购卡，重新评估移除已停用的计划项，保护采购记录', () => {
    const data = empty()
    data.demand.on.oss = true
    const apply = () => adopt(data, calculate(data.demand)[1])
    apply()
    expect(data.cards.map((c) => c.state)).toEqual(['待采购', '待采购', '待采购'])
    expect(data.cards[0].fields.find((f) => f.label === '实例规格').goal).toBe('ecs.g8i.large')
    data.demand.on.oss = false
    apply()
    expect(data.cards.length).toBe(2)
    data.cards[0].touched = true
    data.cards[0].fields.find((f) => f.label === '系统盘 GiB').goal = '120'
    data.demand.system = 80
    data.demand.users = 500
    apply()
    expect(data.cards[0].fields.find((f) => f.label === '系统盘 GiB').goal).toBe('120')
    expect(data.cards[0].fields.find((f) => f.label === 'vCPU').goal).toBe('8')
    expect(procurement(data.cards)).toHaveLength(3)
    data.cards[0].state = '已到位'
    data.cards[0].checked = '2026-12-25'
    expect(progress(data.cards).done).toBe(1)
    expect(procurement(data.cards)).toHaveLength(2)
    expect(apply).toThrow()
  })
  it('部署路径合并相同入口，保留分支与下游说明', () => {
    const [root] = branchTree([
      ['网关｜HTTPS', '静态页面'],
      ['网关｜HTTPS', 'API', 'DB'],
      ['网关｜HTTPS', 'API', '缓存']
    ])
    expect(root.note).toBe('HTTPS')
    expect(root.leaves).toBe(3)
    expect(root.children).toHaveLength(2)
    expect(root.children[1].children.map((n) => n.name)).toEqual(['DB', '缓存'])
  })
  it('项目模板带入任务与技术选型，保留提交和人工审批限制', () => {
    const p = aiText(
      {
        promptBody: '优先验证筛选',
        services: [{ name: 'Vue', version: '3' }],
        privateNote: '不要输出'
      },
      'OMS-T3',
      '查询',
      '条件清空'
    )
    for (const text of ['优先验证筛选', 'Vue 3', '条件清空', '[OMS-T3]', '禁止代审']) expect(p).toContain(text)
    expect(p).not.toContain('不要输出')
  })
  it('导出防表格公式注入，提示词保留真实任务编号', () => {
    expect(toCsv([['=1+2']])).toContain("'=1+2")
    expect(aiText({}, 'TEST-T1', '接口')).toContain('[TEST-T1]')
  })
})
