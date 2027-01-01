import { describe, expect, it } from 'vitest'
import { eventLines } from '../../gogoscrum-web-client/src/v3/eventBrief.js'

describe('会议要点', () => {
  it('区分正文、段落标题、截止日期和约定时间', () => {
    const lines = eventLines('确认事项　先交付查询\n暴露的问题：两种口径\n下一步安排　2027 年 1 月 15 日前交付\n• 暂定 1 月 15 日左右复盘')
    expect(lines.map(line => line.label)).toEqual(['确认事项','暴露的问题','下一步安排',undefined])
    expect(lines.flatMap(line => line.parts.filter(p => p.time).map(p => p.text))).toEqual(['2027 年 1 月 15 日前','暂定 1 月 15 日左右'])
  })
  it('匹配具体时刻与阶段，不将数量、单价和版本号识别为时间', () => {
    const line = eventLines('项目第一个月先做 1.0，100 GB，约 200 题，周五下午三点讨论，2027-01-15 18:00前提交')[0]
    expect(line.parts.filter(p => p.time).map(p => p.text)).toEqual(['项目第一个月','周五下午三点','2027-01-15 18:00前'])
  })
  it('保留旧事件原文，不将正文内的同名词视为段落标题', () => {
    const source = '待确认的内容还有 <b>一项</b>'
    expect(eventLines(source)[0]).toEqual({ label:undefined, parts:[{text:source}] })
  })
})
