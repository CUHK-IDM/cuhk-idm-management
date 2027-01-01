<script setup>
import EventBrief from './EventBrief.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import dayjs from 'dayjs'
import { codeLabel, plain, STATUS } from './core'
import { kinds } from './milestones'
import { anchoredScroll, arrangeEvents, clamp, clusterMarks, projectPeriod } from './projectTimeline'

const props = defineProps({ data:Object, tasks:Array, events:Array, root:String })
const emit = defineEmits(['open','open-event'])
const scroller = ref(null)
const leftHeader = ref(null)
const width = ref(780)
const left = ref(0)
const range = computed(() => projectPeriod(props.data))
const step = ref(36)
const fit = computed(() => width.value / range.value.days)
const scale = computed(() => Math.max(fit.value,step.value))
const extent = computed(() => Math.round(scale.value*range.value.days))
const dayNo = date => dayjs(date).startOf('day').diff(range.value.first,'day')
const midpoint = date => (dayNo(date)+0.5)*scale.value
const todayX = computed(() => midpoint(props.data.today))
const visibleToday = computed(() => todayX.value >= 0 && todayX.value <= extent.value)
const stamp = n => range.value.first.add(n,'day')
const startIndex = computed(() => Math.max(0, Math.floor(left.value / scale.value)))
const endIndex = computed(() => Math.min(range.value.days-1, Math.ceil((left.value+width.value)/scale.value)-1))
const heading = computed(() => {
  const a = stamp(startIndex.value), b = stamp(endIndex.value)
  return a.format('YYYY年M月D日') + ' – ' + b.format(a.year()===b.year() ? 'M月D日' : 'YYYY年M月D日')
})
const scrollTo = x => {
  if (!scroller.value) return
  scroller.value.scrollLeft = clamp(x,0,Math.max(0,extent.value-width.value))
  onScroll()
}
const onScroll = () => { left.value = scroller.value.scrollLeft }
function today() { scrollTo(todayX.value-width.value*0.6) }
const presets = {日:92,周:36,月:10}
const selected = computed(() => step.value === 0 ? '全程' : step.value >= 64 ? '日' : step.value >= 21 ? '周' : '月')
async function zoom(value, anchor = width.value/2) {
  const before = scale.value
  const x = left.value
  step.value = value
  const after = scale.value
  await nextTick()
  scrollTo(anchoredScroll(x, anchor, before, after))
}
function increment(factor) {
  const next = scale.value*factor
  if (next <= fit.value) return zoom(0)
  zoom(clamp(next, Math.min(fit.value,1), Math.max(168,fit.value*1.5)))
}
let drag
const dragging = ref(false)
function down(e) {
  if (e.button!==0 || e.pointerType==='touch' || e.clientX < leftHeader.value.getBoundingClientRect().right) return
  drag = {x:e.clientX,left:left.value,id:e.pointerId}
}
function move(e) {
  if (!drag || e.pointerId!==drag.id || !(e.buttons & 1)) return
  const dx = e.clientX - drag.x
  if (!dragging.value && Math.abs(dx)<4) return
  if (!dragging.value) scroller.value.setPointerCapture(e.pointerId)
  dragging.value = true
  scrollTo(drag.left-dx)
}
let stopClick = false
function up() {
  if (dragging.value) {
    stopClick = true
    setTimeout(()=>{stopClick=false},0)
  }
  drag = null
  dragging.value = false
}
function click(e) {
  if (stopClick) {e.preventDefault();e.stopPropagation()}
}
let observer
function measure() {
  width.value = Math.max(60,scroller.value.clientWidth-leftHeader.value.offsetWidth)
}
onMounted(async () => {
  observer = new ResizeObserver(measure)
  observer.observe(scroller.value)
  observer.observe(leftHeader.value)
  measure()
  await nextTick()
  if (scroller.value) today()
})
onBeforeUnmount(() => observer?.disconnect())
watch(() => range.value.first.valueOf(),(start,old) => {
  const offset = dayjs(old).diff(dayjs(start),'day')*scale.value
  const x = left.value + offset
  nextTick(() => scrollTo(x))
})

// 仅绘制可见范围附近的表头刻度。滚动及放大多年项目时，不按任务重复生成每日网格。
const stride = computed(() => scale.value>=24 ? 1 : scale.value>=7 ? 7 : Math.ceil(58/scale.value/7)*7)
const ticks = computed(() => {
  const out = []
  const gap = stride.value
  const first = Math.max(0, Math.floor(startIndex.value/gap-1)*gap)
  for (let n=first; n<=Math.min(range.value.days-1,endIndex.value+gap); n+=gap) {
    const d = stamp(n)
    out.push({ n, text:gap===1 ? d.format('D') : d.format('M/D'), week:'日一二三四五六'[d.day()],
      weekend:gap===1 && [0,6].includes(d.day()), today:gap===1 && d.isSame(props.data.today,'day'),
      width:Math.min(gap,range.value.days-n)*scale.value })
  }
  return out
})
const months = computed(() => {
  const out = []
  const unit = scale.value*30 < 68 ? 'year':'month'
  let d = stamp(startIndex.value).startOf(unit)
  while (!d.isAfter(stamp(endIndex.value))) {
    const next = d.add(1,unit)
    const a = Math.max(0,dayNo(d))*scale.value
    const b = Math.min(range.value.days,dayNo(next))*scale.value
    out.push({x:a,w:b-a,label:d.format(unit==='month' ? 'YYYY年M月':'YYYY年')})
    d = next
  }
  return out
})
const fmt = d => dayjs(d).format('M/D')
const meeting = event => ['MEETING','TRAINING','REVIEW'].includes(event.kind)
const eventWidth = computed(() => Math.min(extent.value,width.value,clamp(scale.value*4.5,206,254)))
// Prefer a clause boundary to splitting a meeting topic mid-word.
function topicParts(name) {
  const parts = name.split(/(?<=[，；：])/u)
  const lineLength = Math.floor((eventWidth.value - 24) / 14)
  return parts.length === 2 && parts.every(p => p.length <= lineLength) ? parts : [name]
}
const eventStep = computed(() => eventWidth.value < 188 ? 102 : 86)
const layout = computed(() => arrangeEvents(props.events.map(e=>({e,x:midpoint(e.date)})),extent.value,eventWidth.value))
const visibleLanes = computed(() => layout.value.cards.reduce((n,c) =>
  c.left+eventWidth.value > left.value && c.left < left.value+width.value ? Math.max(n,c.lane+1) : n, 0))
const eventIndex = ref(0)
function nearest() {
  const center = left.value+width.value/2
  const cards = layout.value.cards
  eventIndex.value = cards.reduce((best,c,i) => Math.abs(c.x-center)<Math.abs(cards[best].x-center) ? i : best,0)
  goEvent(0)
}
function goEvent(dir) {
  const cards = layout.value.cards
  if (!cards.length) return
  eventIndex.value = (eventIndex.value+dir+cards.length)%cards.length
  scrollTo(cards[eventIndex.value].x-width.value/2)
  scroller.value.querySelectorAll('.event-row')[eventIndex.value]?.focus({preventScroll:true})
}

const color = s => s==='ARCHIVED' ? '#16967b' : s==='TODO' ? '#78869d' : STATUS[s]?.color
const rows = computed(() => props.tasks.map(t => {
  const start = t.planned_start || t.created_time
  const end = t.archived_at || t.due_time || (t.status==='DEV' ? props.data.today : start)
  const from = Math.min(dayNo(start),dayNo(end))
  const to = Math.max(from,dayNo(end))
  const x = from*scale.value
  const w = Math.max(5,(to-from+1)*scale.value)
  const marks = [
    ...t.nodes.map(m=>({kind:'node',x:midpoint(m.done_at || m.planned_date),name:m.name,done:!!m.done_at,
      label:(m.done_at?'完成 ':'计划 ')+fmt(m.done_at || m.planned_date)+' · '+m.name})),
    ...t.points.filter(p=>!p.milestone_id).map(p=>({kind:'progress',x:midpoint(p.created_at),
      label:fmt(p.created_at)+' '+(p.nickname||'')+' · '+plain(p.content)})),
    ...t.fails.map(f=>({kind:'fail',x:midpoint(f.concluded_at),label:fmt(f.concluded_at)+' · 第 '+f.round_no+' 轮测试不通过'}))
  ]
  const last = t.points.at(-1)
  const summary = last ? plain(last.content) : plain(t.description_preview)
  return { t, x, w, from, to, start, end, summary, last,
    status:t.status==='ARCHIVED'?'已完成':STATUS[t.status]?.name,
    marks:clusterMarks(marks,scale.value<21?26:18),
    baseline:t.baseline_due && t.due_time && !dayjs(t.baseline_due).isSame(t.due_time,'day') ? midpoint(t.baseline_due):null }
}).sort((a,b)=>b.from-a.from || a.t.seq-b.t.seq))
// 浏览较早日期时先列出与窗口相交的任务，保留全部记录及原有相对顺序。
const ordered = computed(() => {
  const onScreen = [], outside = []
  for (const row of rows.value) {
    const list = row.from<=endIndex.value && row.to>=startIndex.value ? onScreen : outside
    list.push(row)
  }
  return onScreen.concat(outside)
})
const labelPosition = row => {
  const start = Math.max(left.value+8,Math.min(row.x+7,left.value+width.value-200))
  return {left:start+'px',maxWidth:Math.max(20,Math.min(480,left.value+width.value-start-10))+'px'}
}
function locate(row) {scrollTo(row.x + Math.min(row.w/2,width.value*0.28)-width.value/2)}
</script>

<template>
  <section class="gantt">
    <div class="bar-tools">
      <h3>项目时间线</h3>
      <div class="nav">
        <button aria-label="上一段" title="上一段" @click="scrollTo(left-width*.8)"><el-icon><ArrowLeft/></el-icon></button>
        <span>{{ heading }}</span>
        <button aria-label="下一段" title="下一段" @click="scrollTo(left+width*.8)"><el-icon><ArrowRight/></el-icon></button>
      </div>
      <div class="controls">
        <button @click="today">回到今天</button>
        <div class="presets">
          <button v-for="(value,name) in presets" :key="name" :aria-pressed="name===selected" @click="zoom(value)">{{ name }}</button>
          <button :aria-pressed="selected==='全程'" @click="zoom(0)">全程</button>
        </div>
        <button class="zoom-step" aria-label="缩小时间刻度" @click="increment(.75)">−</button>
        <button class="zoom-step" aria-label="放大时间刻度" @click="increment(1.33)">+</button>
      </div>
    </div>
    <div class="key">
      <span><i class="p-dot"/>普通进展</span>
      <span><i class="p-node"/>计划节点</span>
      <span><i class="p-node filled"/>已达成</span>
      <span><i class="p-end"/>实际完成</span>
      <span v-if="tasks.some(t=>t.fails.length)" class="fail">× 测试未通过</span>
      <small>左右拖动平移 · 滚轮上下滚动 · 右上角 − / + 缩放</small>
    </div>
    <div ref="scroller" tabindex="0" class="scroll" :class="{dragging}" aria-label="项目时间线，左右方向键平移"
      :style="{'--track':extent+'px','--tick':stride*scale+'px','--today':todayX+'px'}"
      @scroll.passive="onScroll" @pointerdown="down" @pointermove="move" @pointerup="up"
      @pointercancel="up" @lostpointercapture="up" @click.capture="click"
      @keydown.left.self.prevent="scrollTo(left-120)" @keydown.right.self.prevent="scrollTo(left+120)">
      <div class="sheet">
        <div class="r calendar">
          <div ref="leftHeader" class="side">
            <b>任务与事件</b>
            <span>{{ tasks.length }} 项任务 · {{ events.length }} 个事件</span>
          </div>
          <div class="axis">
            <div v-for="m in months" :key="m.x" class="month" :style="{left:m.x+'px',width:m.w+'px'}">
              <b :style="{marginLeft:Math.max(0,left-m.x)+'px'}">{{ m.label }}</b>
            </div>
            <span v-for="d in ticks" :key="d.n" class="tick" :class="{weekend:d.weekend,current:d.today}" :style="{left:d.n*scale+'px',width:d.width+'px'}">
              {{ d.text }} <small v-if="scale>=60">周{{d.week}}</small>
            </span>
            <span v-if="visibleToday" class="today">今天</span>
          </div>
        </div>
        <div v-if="events.length" class="r events" :style="{height:Math.max(90,visibleLanes*eventStep+14)+'px'}">
          <div class="side event-title">
            <b><el-icon><Flag/></el-icon>项目事件 <em>{{ events.length }}</em></b>
            <div><button title="首个事件" @click="eventIndex=0;goEvent(0)">最早</button>
              <button title="上个事件" @click="goEvent(-1)"><el-icon><ArrowLeft/></el-icon></button>
              <button title="下个事件" @click="goEvent(1)"><el-icon><ArrowRight/></el-icon></button>
              <button title="最后一个事件" @click="eventIndex=events.length-1;goEvent(0)">最新</button>
            </div>
          </div>
          <div class="axis">
            <button v-if="!visibleLanes" class="no-event" :style="{left:left+width/2+'px'}" @click="nearest">前往最近事件 →</button>
            <button v-for="{e,x,lane,left:pos} in layout.cards" :key="e.id" class="event-row"
              :class="{closed:e.actual_day,meeting:meeting(e),narrow:eventWidth<188}" :title="e.name"
              aria-haspopup="dialog"
              :style="{left:pos+'px',width:eventWidth+'px',top:10+lane*eventStep+'px',height:eventStep-10+'px','--point':clamp(x-pos,4,eventWidth-4)+'px'}"
              @click="emit('open-event',e)">
              <img v-if="e.photos.length && !meeting(e)" :src="'/api'+root+'/photos/'+e.photos[0]" alt="" draggable="false" loading="lazy"/>
              <span class="event-meta">
                <b>{{ fmt(e.date) }}</b>{{ kinds[e.kind] || '事件' }} · {{ e.state }}
                <el-icon v-if="e.files.length || (meeting(e) && e.photos.length)"><Paperclip/></el-icon>
                <el-icon class="detail-arrow"><ArrowRight/></el-icon>
              </span>
              <strong v-if="meeting(e)"><span v-for="(part,i) in topicParts(e.name)" :key="i">{{ part }}</span></strong>
              <strong v-else>{{ e.name }}</strong>
              <small v-if="!meeting(e) && (e.summary || e.notes)"><EventBrief :text="(e.summary || e.notes).split('\n')[0]" /></small>
            </button>
          </div>
        </div>
        <div v-for="row in ordered" :key="row.t.id" class="r task-row" :style="{'--tone':color(row.t.status)}">
          <div class="side item">
            <button class="task-name" @click="emit('open',row.t)" :title="row.t.name">
              <b>{{ row.t.name }}</b>
              <span><em>{{ row.status }}</em> {{ row.t.owner_name || '未指定' }} · {{ fmt(row.start) }} – {{ row.t.due_time ? fmt(row.t.due_time) : '不限期' }}</span>
            </button>
            <button class="locate" :aria-label="'定位 '+row.t.name" title="定位到任务排期" @click="locate(row)"><el-icon><Aim/></el-icon></button>
          </div>
          <div class="axis" @click="emit('open',row.t)">
            <div class="task-bar" :style="{left:row.x+'px',width:row.w+'px'}">
              <span v-if="row.w>65">{{ codeLabel(row.t.code,'TASK') }}<template v-if="row.w>178"> · {{ fmt(row.start) }} – {{ row.t.archived_at||row.t.due_time ? fmt(row.end) : '不限期' }}</template></span>
            </div>
            <i v-if="row.baseline!=null" class="baseline" :style="{left:row.baseline+'px'}" :title="'原定截止 '+fmt(row.t.baseline_due)" />
            <i v-if="row.t.archived_at" class="end-point" :style="{left:midpoint(row.t.archived_at)+'px'}" :title="'实际完成 '+fmt(row.t.archived_at)"/>
            <div v-for="g in row.marks" :key="g.x" class="mark" :style="{left:g.x+'px'}" :title="g.label">
              <i v-if="g.main.kind==='node'" class="p-node" :class="{filled:g.main.done}"/>
              <b v-else-if="g.main.kind==='fail'" class="fail">×</b>
              <i v-else class="p-dot"/>
              <sup v-if="g.items.length>1">{{ g.items.length }}</sup>
            </div>
            <div class="summary" :style="labelPosition(row)">
              <b v-if="row.x+row.w<left" class="past">← {{ fmt(row.end) }}</b>
              <b v-else-if="row.x>left+width" class="past">{{ fmt(row.start) }} →</b>
              <b v-if="row.t.nodes.length" class="node-label">◇ {{ row.t.node_done }}/{{ row.t.node_total }} {{ row.t.nodes.find(n=>!n.done_at)?.name || row.t.nodes.at(-1).name }}</b>
              <b v-if="row.last">{{ fmt(row.last.created_at) }} 进展</b>
              <b v-else-if="row.summary">描述</b>
              <span>{{ row.summary || (row.t.archived_at ? fmt(row.t.archived_at)+' 已完成' : '暂无进展') }}</span>
            </div>
          </div>
        </div>
        <div v-if="visibleToday" class="today-line"/>
      </div>
      <el-empty v-if="!rows.length" description="当前范围没有任务" :image-size="60"/>
    </div>
  </section>
</template>

<style scoped>
.gantt{--bg:var(--el-bg-color);--soft:var(--el-fill-color-lighter);--ink:var(--el-text-color-primary);--teal:var(--el-color-primary);--side:clamp(252px,22vw,346px);border:1px solid var(--line);border-radius:14px;overflow:hidden;background:var(--bg);color:var(--ink)}
.gantt *{box-sizing:border-box}
button{font:inherit;color:inherit;border:none;background:none;padding:0;cursor:pointer}
button:focus-visible,.event-row:focus{outline:2px solid var(--teal);outline-offset:-2px}
.bar-tools,.nav,.controls,.presets,.key,.key span,.event-title b,.event-title div,.item,.mark,.summary,.event-meta{display:flex;align-items:center}
.bar-tools,.key{padding:15px 19px;gap:10px 18px;flex-wrap:wrap}
.bar-tools{padding-bottom:0}
.bar-tools h3{font-size:17px;margin:0}
.bar-tools button,.event-title button{height:29px;padding:0 9px;display:inline-flex;justify-content:center;align-items:center;border-radius:6px}
.bar-tools button:hover,.event-title button:hover,.locate:hover{background:var(--el-color-primary-light-9);color:var(--teal)}
.nav,.controls,.event-title div{font-size:13px;color:var(--el-text-color-regular);gap:5px}
.nav{font-variant-numeric:tabular-nums}
.nav span{min-width:162px;text-align:center}
.controls,.key small{margin-left:auto}
.controls{flex-wrap:wrap}
.controls .zoom-step{font-size:18px;width:27px;border:1px solid var(--line)}
.presets{padding:3px;gap:2px;border-radius:8px;background:var(--well);margin:0 5px}
.presets button{min-width:37px;height:26px}
.presets button[aria-pressed=true]{color:var(--teal);background:var(--bg);box-shadow:0 1px 4px #16303e1f;font-weight:650}
.key,.key small{color:var(--muted);font-size:12px}
.key span{gap:7px}
.scroll{overflow:auto;position:relative;max-height:max(495px,calc(100dvh - 330px));border-top:1px solid var(--line);scrollbar-color:var(--el-border-color-darker) var(--well);overscroll-behavior-x:contain;user-select:none;overflow-anchor:none;isolation:isolate}
.sheet{width:calc(var(--side) + var(--track));position:relative}
.r{display:grid;grid-template-columns:var(--side) var(--track);border-bottom:1px solid var(--line)}
.side{position:sticky;left:0;z-index:4;border-right:1px solid var(--line);box-shadow:3px 0 7px #18304505;background:var(--bg);padding:0 16px}
.axis{position:relative;cursor:grab;background:repeating-linear-gradient(to right,transparent 0 calc(var(--tick) - 1px),var(--line) calc(var(--tick) - 1px) var(--tick));overflow:hidden}
.dragging .axis,.dragging .axis *{cursor:grabbing}
.calendar{position:sticky;top:0;z-index:7;height:62px;background:var(--soft)}
.calendar .side,.event-title{display:flex;flex-direction:column;justify-content:center;gap:6px;font-size:14px;background:var(--soft)}
.calendar .side span{font-size:12px;color:var(--muted)}
.calendar .axis{font-size:12px;color:var(--muted)}
.month,.tick{position:absolute;white-space:nowrap;overflow:hidden;border-right:1px solid var(--line)}
.month{height:30px;line-height:30px;top:0;background:var(--soft);border-bottom:1px solid var(--line);color:var(--ink)}
.month b{padding:0 9px;font-weight:550}
.tick{top:30px;bottom:0;display:grid;grid-auto-flow:column;place-items:center;font-variant-numeric:tabular-nums;background:var(--bg)}
.tick small{font-size:11px}
.tick.weekend{background:var(--soft);color:var(--el-text-color-placeholder)}
.tick.current{font-weight:bold;color:var(--teal);background:var(--el-color-primary-light-9)}
.today{position:absolute;left:clamp(18px,var(--today),calc(100% - 18px));transform:translateX(-50%);top:5px;padding:2px 6px;border-radius:5px;background:var(--teal);color:white;line-height:16px}
.today-line{position:absolute;pointer-events:none;top:60px;bottom:0;left:calc(var(--side) + var(--today));border-left:1px dashed var(--teal);opacity:.66}
.events{background:var(--soft)}
.no-event{position:absolute;top:50%;transform:translate(-50%,-50%);padding:6px 10px;border:1px solid var(--line);border-radius:7px;background:var(--bg);font-size:12px;color:var(--teal);white-space:nowrap}
.event-title{gap:10px;align-items:flex-start}
.event-title b{gap:7px}
.event-title em{font-size:12px;font-style:normal;color:var(--muted)}
.event-title button{height:24px;font-size:12px;padding:0 6px;border:1px solid var(--line);background:var(--bg)}
.event-row{position:absolute;display:flex;flex-direction:column;justify-content:center;align-items:flex-start;gap:5px;border:1px solid color-mix(in srgb,var(--event) 23%,var(--line));border-radius:9px;padding:6px 10px;text-align:left;--event:#6655bf;background:color-mix(in srgb,var(--event) 5%,var(--bg));z-index:2}
.event-row.closed{--event:var(--teal)}
.event-row:hover{border-color:var(--event);box-shadow:0 3px 6px #16303e15}
.event-row::before{content:'';position:absolute;left:var(--point);top:0;transform:translate(-50%,-60%) rotate(45deg);width:8px;height:8px;border-radius:2px;background:var(--event)}
.event-row img{position:absolute;right:6px;top:7px;width:40px;height:53px;object-fit:cover;border-radius:5px}
.event-row:has(img){padding-right:53px}
.event-meta{width:100%;font-size:12px;color:color-mix(in srgb,var(--event) 85%,var(--ink));gap:5px;white-space:nowrap}
.event-row .detail-arrow{margin-left:auto}
.event-row.meeting{background:var(--bg);border-left:3px solid var(--event);box-shadow:0 2px 5px #18304508}
.event-row.meeting:hover{background:color-mix(in srgb,var(--event) 6%,var(--bg));border-color:var(--event)}
.event-row.meeting > strong:last-child{font-size:14px;line-height:19px;text-wrap:balance}
.event-row.meeting > strong > span:not(:only-child){display:inline-block}
.event-row.narrow > strong:last-child{-webkit-line-clamp:3;font-size:13px}
.event-row.narrow .event-meta{font-size:11px;gap:3px}
.event-row small :deep(.event-line){display:inline;white-space:nowrap}
.event-row > strong,.event-row small,.task-name b,.task-name span,.summary span,.summary .node-label{display:block;max-width:100%;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.event-row > strong{font-size:13px;font-weight:600}
.event-row > strong:last-child{display:-webkit-box;white-space:normal;-webkit-box-orient:vertical;-webkit-line-clamp:2;line-height:17px;overflow-wrap:anywhere}
.event-row small{color:var(--muted);font-size:11px}
.item{justify-content:space-between;gap:7px}
.task-name{flex:1;min-width:0;text-align:left}
.task-name b{font-size:14px;font-weight:550;margin-bottom:7px}
.task-name span{color:var(--muted);font-size:12px}
.task-name em{display:inline-block;padding:1px 6px;margin-right:6px;font-style:normal;border-radius:5px;background:color-mix(in srgb,var(--tone) 10%,var(--bg));color:color-mix(in srgb,var(--tone) 80%,var(--ink))}
.locate{flex:none;width:24px;height:26px;color:var(--el-text-color-secondary);border-radius:6px;display:grid;place-items:center}
.task-row,.task-row .side{height:78px}
.task-row .side{height:77px}
.task-row:hover,.task-row:hover .side{background-color:var(--el-color-primary-light-9)}
.task-row:hover .task-name b{color:var(--teal)}
.task-bar{position:absolute;top:11px;line-height:24px;height:24px;border-radius:6px;overflow:hidden;white-space:nowrap;background:color-mix(in srgb,var(--tone) 17%,var(--bg));border-left:3px solid var(--tone);color:color-mix(in srgb,var(--tone) 67%,var(--ink));font-size:12px}
.task-bar span{padding-left:8px;pointer-events:none}
.mark,.baseline,.end-point{position:absolute;z-index:1}
.mark{top:35px;transform:translate(-50%,-50%);height:17px;justify-content:center}
.mark sup{position:absolute;left:100%;font-size:10px;font-weight:600;top:1px}
.p-node,.p-dot,.p-end,.end-point{display:inline-block;background:var(--teal);width:8px;height:8px;box-shadow:0 0 0 2px var(--bg);border-radius:50%;flex-shrink:0}
.p-node{background:var(--bg);width:10px;height:10px;border:2px solid #cc841b;transform:rotate(45deg);border-radius:2px}
.p-node.filled{background:#cc841b}
.p-dot{background:#4e80cd;width:6px;height:6px}
.end-point{top:19px;transform:translateX(-50%)}
.baseline{top:6px;bottom:38px;border-left:2px dashed var(--muted)}
.fail{color:var(--el-color-danger);font-weight:700}
.summary{position:absolute;top:46px;gap:7px;white-space:nowrap;overflow:hidden;font-size:12px;color:var(--el-text-color-regular);height:21px}
.summary b{font-size:11px;font-weight:500;color:var(--muted);flex-shrink:0}
.summary .node-label{max-width:42%;color:color-mix(in srgb,#cc841b 78%,var(--ink))}
.summary .past{color:var(--tone)}
@media(max-width:850px){.gantt{--side:205px}.bar-tools,.key{padding:11px 12px;gap:8px 12px}.controls,.key small{margin:0}.side{padding:0 9px}.locate{display:none}.event-title div{gap:3px}.nav span{min-width:0}}
@media(max-width:560px){.gantt{--side:min(41vw,162px)}.task-name b{font-size:12px}.item{gap:0}.task-name em{margin-right:3px}.event-title div button{padding:0 3px}.controls button{padding:0 5px}.presets{margin:0}.presets button{min-width:27px}.calendar .side span{font-size:10px}.key small{display:none}.summary .node-label{max-width:70%}}
</style>
