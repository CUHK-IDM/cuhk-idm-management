import { describe, it, expect } from 'vitest'
import { projectPeriod, arrangeEvents, clusterMarks, anchoredScroll } from '../../gogoscrum-web-client/src/v3/projectTimeline.js'

describe('项目时间线', () => {
  it('包括早于建档的迭代和已经提前完成的任务原定截止日', () => {
    const period = projectPeriod({
      today:'2026-12-30',project:{created_time:'2026-12-23'},
      sprints:[{start_date:'2026-11-30',end_date:'2027-01-10'}],
      tasks:[{created_time:'2026-12-20',archived_at:'2026-12-25',due_time:'2027-01-16'}]
    })
    expect(period.first.format('YYYY-MM-DD')).toBe('2026-11-30')
    expect(period.last.format('YYYY-MM-DD')).toBe('2027-01-16')
    expect(period.days).toBe(48)
  })
  it('有明确开始日期时从项目开始，用事件实绩扩展尾部，已结束项目不会延长到今天', () => {
    const period = projectPeriod({today:'2027-05-01',project:{start_date:'2026-12-01'},
      events:[{plan_day:'2026-12-17',date:'2026-12-31'}]})
    expect(period.days).toBe(31)
    expect(projectPeriod({today:'2026-12-01'}).days).toBe(1)
  })
  it('相邻事件错行且不超出日期网格，远端事件复用空位', () => {
    const {cards,rows} = arrangeEvents([{x:10},{x:22},{x:29},{x:995}],1000,200)
    expect(rows).toBe(3)
    expect(cards.map(c=>c.lane)).toEqual([0,1,2,0])
    expect(cards.at(-1).left).toBe(800)
  })
  it('同日会议纵向对齐，日期不同的会议可复用空位', () => {
    const {cards,rows}=arrangeEvents([{x:40},{x:40},{x:40},{x:680},{x:680}],880,245)
    expect(rows).toBe(3)
    expect(cards.map(c=>c.lane)).toEqual([0,1,2,0,1])
    expect(cards[3].left).toBe(cards[4].left)
    expect(cards[3].left).toBe(680-245/2)
  })
  it('合并密集进展时保留关键节点，刻度以鼠标位置为锚点', () => {
    const marks = clusterMarks([{x:5,kind:'progress'},{x:8,kind:'node'},{x:100,kind:'progress'}],20)
    expect(marks).toHaveLength(2)
    expect(marks[0].main.kind).toBe('node')
    expect(marks[0].items).toHaveLength(2)
    expect((anchoredScroll(150,90,12,45)+90)/45).toBe((150+90)/12)
  })
})
