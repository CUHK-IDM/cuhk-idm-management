// Keep stored event notes plain text. Only recognized labels and dates receive emphasis.
const label = /^(确认事项|已确认事项|讨论事项|会议结论|暴露的问题|存在问题|下一步安排|待确认事项|待核对|待确认|排除原因|下一步|已决|待办|方案)(?:\s*[：:]\s*|\s+)(.+)$/u
const time = /(?:暂定\s*)?(?:(?:\d{4}\s*年\s*)?\d{1,2}\s*月\s*(?:\d{1,2}\s*[日号]|上旬|中旬|下旬|初|底|末)?|\d{4}[-/]\d{1,2}[-/]\d{1,2}|(?:本|下|上|这)?周[一二三四五六日天末]|(?:本|下|上|这)周|(?:本|下个)月(?:初|底|末)?|(?:项目|试点)?第[一二三四五六七八九十\d]+个(?:月|星期)|(?:今|明|当|后)天|月底|年底|春节|复盘会前)(?:\s*(?:上午|下午|中午|晚上)?\s*(?:\d{1,2}[:：]\d{2}|[一二三四五六七八九十\d]{1,3}点半?))?(?:之前|以前|前|后|起|左右|当天|期间)?|(?:上午|下午|中午|晚上)\s*[一二三四五六七八九十\d]{1,3}点半?(?:之前|前|后|左右)?|(?:上午|下午|中午|晚上)?\s*\d{1,2}[:：]\d{2}(?:\s*[-–至]\s*\d{1,2}[:：]\d{2})?(?:之前|前|后|左右)?/gu

export function eventLines(text) {
  return (text || '').split(/\r?\n/).map(line => {
    const source = line.trim()
    const m = source.match(label)
    const content = m ? m[2] : source
    const parts = []
    let start = 0
    for (const hit of content.matchAll(time)) {
      if (start < hit.index) parts.push({ text: content.slice(start,hit.index) })
      parts.push({ text: hit[0], time: true })
      start = hit.index + hit[0].length
    }
    if (start < content.length) parts.push({ text:content.slice(start) })
    return { label:m?.[1], parts }
  })
}
