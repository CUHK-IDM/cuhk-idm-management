<script setup>
// 甘特图（9.1 ②）：按需求分组，内部安排在最后；项目推进事件行；只读，不支持拖拽改期。
import { ref, computed } from 'vue'
import dayjs from 'dayjs'
import { STATUS, day, full } from './core'

const props = defineProps({
  tasks:        { type: Array, default: () => [] },
  requirements: { type: Array, default: () => [] },
  events:       { type: Array, default: () => [] },   // 项目推进事件
  scale:        { type: String, default: 'week' },    // 'day' | 'week' | 'month'
})
const emit = defineEmits(['open', 'openEvent'])

const ROW = 34

// px per day：日96 周32 月8
const px = computed(() => ({ day: 96, week: 32, month: 8 }[props.scale] ?? 32))

const start = (t) => dayjs(t.planned_start || t.created_time).startOf('day')
const end   = (t) => dayjs(t.due_time || t.planned_start || t.created_time)

const range = computed(() => {
  const today = dayjs().startOf('day')
  let a = today.subtract(props.scale === 'day' ? 2 : 3, 'day')
  let b = today.add(props.scale === 'day' ? 14 : 10, 'day')
  for (const t of props.tasks) {
    if (start(t).isBefore(a)) a = start(t)
    if (end(t).isAfter(b)) b = end(t)
    if (t.baseline_due && dayjs(t.baseline_due).isAfter(b)) b = dayjs(t.baseline_due)
  }
  for (const e of props.events) {
    const d = dayjs(e.planned_date)
    if (d.isBefore(a)) a = d
    if (d.isAfter(b)) b = d
  }
  a = a.subtract(1, 'day').startOf('day')
  b = b.add(3, 'day').startOf('day')
  // cap: day→90, week→400, month→730
  const cap = { day: 90, week: 400, month: 730 }[props.scale] ?? 400
  return { a, days: Math.min(b.diff(a, 'day') + 1, cap) }
})

const x = (v) => (dayjs(v).diff(range.value.a, 'minute') / 1440) * px.value
const days = computed(() => Array.from({ length: range.value.days }, (_, i) => range.value.a.add(i, 'day')))

// 计算画布宽度：至少撑满容器（由 CSS min-width:100% 控制），这里只提供最小值
const width = computed(() => range.value.days * px.value)

const months = computed(() => {
  const out = []
  days.value.forEach((d, i) => {
    const key = d.format('YYYY年M月')
    if (!out.length || out[out.length - 1].key !== key)
      out.push({ key, left: i * px.value, width: 0 })
    out[out.length - 1].width += px.value
  })
  return out
})
const weeks = computed(() => {
  if (props.scale !== 'day') return []
  const out = []
  days.value.forEach((d, i) => {
    if (d.day() === 1 || i === 0) {
      const key = d.format('M月D日') + ' 周'
      out.push({ key, left: i * px.value, width: 0 })
    }
    out[out.length - 1].width += px.value
  })
  return out
})

const todayX = computed(() => x(dayjs()))
const isWeekend = (d) => d.day() === 0 || d.day() === 6
const WEEKDAY = ['日','一','二','三','四','五','六']

// 分组（需求 → 任务）
const groups = computed(() => {
  const order = new Map(props.requirements.map((r, i) => [r.id, i]))
  const m = new Map()
  for (const t of props.tasks) {
    const k = t.requirement_id || ''
    if (!m.has(k)) m.set(k, { id: k, name: k ? t.requirement_name : '内部安排', code: k ? t.requirement_code : '', tasks: [] })
    m.get(k).tasks.push(t)
  }
  return [...m.values()].sort((a, b) => (!a.id) - !b.id || (order.get(a.id) ?? 999) - (order.get(b.id) ?? 999))
})
const lines = computed(() => {
  const out = []
  for (const g of groups.value) {
    out.push({ type: 'group', g })
    for (const t of g.tasks) out.push({ type: 'task', t })
  }
  return out
})

const bar = (t) => {
  const l = x(start(t))
  return { left: l + 'px', width: Math.max(px.value * 0.6, x(end(t)) - l) + 'px', background: STATUS[t.status]?.color }
}
const lateBar = (t) => {
  if (!(t.overdue_days > 0)) return null
  const l = x(end(t))
  return { left: l + 'px', width: Math.max(2, todayX.value - l) + 'px' }
}
const groupSpan = (g) => {
  const s = Math.min(...g.tasks.map((t) => x(start(t))))
  const e = Math.max(...g.tasks.map((t) => x(end(t))))
  return { left: s + 'px', width: Math.max(4, e - s) + 'px' }
}

// 事件类型样式
const EVENT_ICON = { MEETING: '会', REVIEW: '评', MILESTONE: '里', RELEASE: '发', OTHER: '·' }
const EVENT_COLOR = { MEETING: '#4a90d9', REVIEW: '#9b59b6', MILESTONE: '#e67e22', RELEASE: '#27ae60', OTHER: '#7f8c8d' }

// 悬停卡片
const hover = ref(null)
const hoverEvent = ref(null)
const pos = ref({ x: 0, y: 0 })
function enter(e, t) { hover.value = t; hoverEvent.value = null; move(e) }
function enterEvent(e, ev) { hoverEvent.value = ev; hover.value = null; move(e) }
function move(e) { pos.value = { x: Math.min(e.clientX + 14, window.innerWidth - 300), y: e.clientY + 14 } }
</script>

<template>
  <div class="gantt">
    <!-- 左侧标签列 -->
    <div class="left">
      <div class="lhead">任务</div>
      <!-- 事件行标题 -->
      <div v-if="events.length" class="lrow lrow-events">
        <span>项目事件</span>
        <span class="n">{{ events.length }}</span>
      </div>
      <div v-for="(l, i) in lines" :key="i" class="lrow" :class="l.type">
        <template v-if="l.type === 'group'">
          <b :title="l.g.name">{{ l.g.code ? l.g.code + ' ' : '' }}{{ l.g.name }}</b>
          <span class="n">{{ l.g.tasks.length }}</span>
        </template>
        <template v-else>
          <a href="javascript:;" :title="l.t.name" @click="emit('open', l.t)">{{ l.t.name }}</a>
          <span class="owner">{{ l.t.owner_name }}</span>
        </template>
      </div>
    </div>

    <!-- 右侧画布 -->
    <div class="right">
      <div class="canvas" :style="{ width: width + 'px' }">
        <!-- 表头 -->
        <div class="thead">
          <!-- 日视图：月+周两行；其他：月+日两行 -->
          <div class="months">
            <span v-for="m in (scale === 'day' ? weeks : months)" :key="m.key"
                  :style="{ left: m.left + 'px', width: m.width + 'px' }">{{ m.key }}</span>
          </div>
          <div class="days">
            <span v-for="(d, i) in days" :key="i"
                  :class="{ we: isWeekend(d) }"
                  :style="{ left: i * px + 'px', width: px + 'px' }">
              <template v-if="scale === 'day'">
                <span class="ddate">{{ d.date() }}</span>
                <span class="dwd">{{ WEEKDAY[d.day()] }}</span>
              </template>
              <template v-else>
                {{ scale === 'week' || d.date() === 1 || d.day() === 1 ? d.date() : '' }}
              </template>
            </span>
          </div>
        </div>

        <!-- 画布主体 -->
        <!-- 事件行高度 EVENT_ROW=36，task区域 lines.length*ROW -->
        <div class="body" :style="{ height: (events.length ? 36 : 0) + lines.length * ROW + 'px' }">
          <!-- 周末背景 -->
          <template v-if="scale !== 'month'">
            <i v-for="(d, i) in days" v-show="isWeekend(d)" :key="'we'+i"
               class="we-col" :style="{ left: i * px + 'px', width: px + 'px' }" />
          </template>
          <i class="today" :style="{ left: todayX + 'px' }" title="今天" />

          <!-- 项目推进事件行 -->
          <div v-if="events.length" class="brow brow-events">
            <div v-for="ev in events" :key="ev.id"
                 class="ev-pin"
                 :class="{ done: ev.done_at }"
                 :style="{ left: x(dayjs(ev.planned_date).hour(12)) - 10 + 'px', borderColor: EVENT_COLOR[ev.event_type] || '#888' }"
                 @mouseenter="enterEvent($event, ev)" @mousemove="move" @mouseleave="hoverEvent = null"
                 @click="emit('openEvent', ev)">
              <span :style="{ background: EVENT_COLOR[ev.event_type] || '#888' }">
                {{ EVENT_ICON[ev.event_type] || '·' }}
              </span>
            </div>
          </div>

          <!-- 任务行 -->
          <div v-for="(l, i) in lines" :key="i"
               class="brow" :class="l.type"
               :style="{ top: (events.length ? 36 : 0) + i * ROW + 'px' }">
            <i v-if="l.type === 'group'" class="span" :style="groupSpan(l.g)" />
            <template v-else>
              <i v-if="l.t.baseline_due && l.t.delay_days > 0"
                 class="baseline"
                 :style="{ left: x(start(l.t)) + 'px', width: Math.max(2, x(l.t.baseline_due) - x(start(l.t))) + 'px' }" />
              <div class="bar" :style="bar(l.t)"
                   @mouseenter="enter($event, l.t)" @mousemove="move" @mouseleave="hover = null"
                   @click="emit('open', l.t)">
                <span v-if="scale !== 'month'">{{ l.t.code }}</span>
              </div>
              <i v-if="lateBar(l.t)" class="late" :style="lateBar(l.t)" />
              <i v-for="n in l.t.nodes" :key="n.id"
                 class="node"
                 :class="{ done: n.done_at, miss: !n.done_at && dayjs(n.planned_date).isBefore(dayjs(), 'day') }"
                 :style="{ left: x(dayjs(n.planned_date).hour(12)) - 5 + 'px' }"
                 :title="'节点：' + n.name + (n.done_at ? '（已完成 ' + day(n.done_at) + '）' : '（计划 ' + day(n.planned_date) + '）')" />
              <i v-for="(pt, k) in l.t.points" :key="'p'+k"
                 class="point" :style="{ left: x(pt.created_at) - 2 + 'px' }"
                 :title="pt.nickname + '：' + pt.content" />
              <i v-for="f in l.t.fails" :key="'f'+f.round_no"
                 class="fail" :style="{ left: x(f.concluded_at) - 5 + 'px' }"
                 :title="'第 ' + f.round_no + ' 轮测试不通过'">×</i>
            </template>
          </div>
        </div>
      </div>
    </div>

    <!-- 任务悬停卡 -->
    <div v-if="hover" class="card" :style="{ left: pos.x + 'px', top: pos.y + 'px' }">
      <div class="ct">{{ hover.code }} {{ hover.name }}</div>
      <div><span class="st" :style="{ background: STATUS[hover.status]?.color }">{{ STATUS[hover.status]?.name }}</span> {{ hover.owner_name }}</div>
      <div>计划：{{ hover.planned_start ? day(hover.planned_start) : day(hover.created_time) + '（创建）' }} → {{ full(hover.due_time) }}</div>
      <div v-if="hover.delay_days > 0">基线截止 {{ full(hover.baseline_due) }}，已调整 {{ hover.delay_days }} 天</div>
      <div v-if="hover.overdue_days > 0" class="red">已延期 {{ hover.overdue_days }} 天</div>
      <div v-if="hover.node_total">节点 {{ hover.node_done }}/{{ hover.node_total }}，进展 {{ hover.progress_count }} 条</div>
      <div v-if="hover.test_round">测试 {{ hover.test_round }} 轮{{ hover.tester_name ? '，测试人 ' + hover.tester_name : '' }}</div>
    </div>

    <!-- 事件悬停卡 -->
    <div v-if="hoverEvent" class="card" :style="{ left: pos.x + 'px', top: pos.y + 'px' }">
      <div class="ct">{{ hoverEvent.name }}</div>
      <div>{{ { MEETING:'会议', REVIEW:'评审', MILESTONE:'里程碑', RELEASE:'版本发布', OTHER:'其他' }[hoverEvent.event_type] || hoverEvent.event_type }}</div>
      <div>计划日期：{{ hoverEvent.planned_date }}</div>
      <div v-if="hoverEvent.done_at" class="ok">已完成</div>
      <div v-else class="muted">点击编辑或标记完成</div>
    </div>
  </div>
</template>

<style scoped>
.gantt { display: flex; border: 1px solid var(--el-border-color-lighter); border-radius: 8px; overflow: hidden; font-size: 12px; position: relative; }
.left { width: 240px; flex: none; border-right: 1px solid var(--el-border-color-lighter); background: var(--el-bg-color); position: sticky; left: 0; z-index: 3; }
.lhead { height: 44px; line-height: 44px; padding: 0 12px; font-weight: 600; border-bottom: 1px solid var(--el-border-color-lighter); position: sticky; top: 0; background: var(--el-fill-color-light); z-index: 2; }
.lrow { height: 34px; display: flex; align-items: center; gap: 6px; padding: 0 10px 0 20px; border-bottom: 1px solid var(--el-border-color-extra-light); box-sizing: border-box; }
.lrow.group { padding-left: 10px; background: var(--el-fill-color-lighter); }
.lrow-events { padding-left: 10px; background: var(--el-color-primary-light-9); height: 36px; font-weight: 500; color: var(--el-color-primary); }
.lrow b, .lrow a { flex: 1; min-width: 0; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.lrow a { color: var(--el-text-color-primary); text-decoration: none; }
.lrow a:hover { color: var(--el-color-primary); }
.n, .owner { color: var(--el-text-color-secondary); flex: none; }

/* 右侧可横滚，宽度由 canvas 撑开；canvas 至少 100% 宽度 */
.right { flex: 1; overflow-x: auto; overflow-y: visible; min-width: 0; }
.canvas { position: relative; min-width: 100%; }

.thead { height: 44px; position: sticky; top: 0; z-index: 2; background: var(--el-fill-color-light); border-bottom: 1px solid var(--el-border-color-lighter); }
.months, .days { position: relative; height: 22px; }
.months span, .days span { position: absolute; top: 0; height: 22px; line-height: 22px; text-align: center; box-sizing: border-box; overflow: hidden; white-space: nowrap; }
.months span { border-left: 1px solid var(--el-border-color-lighter); text-align: left; padding-left: 6px; font-weight: 600; }
.days span { color: var(--el-text-color-secondary); font-size: 11px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 1px; border-left: 1px solid var(--el-border-color-extra-light); }
.days span.we { color: var(--el-text-color-placeholder); background: var(--el-fill-color-lighter); }
.ddate { font-size: 11px; line-height: 1.1; }
.dwd  { font-size: 10px; color: var(--el-text-color-placeholder); line-height: 1; }

.body { position: relative; }
.we-col { position: absolute; top: 0; bottom: 0; background: var(--el-fill-color-lighter); opacity: 0.5; }
.today { position: absolute; top: 0; bottom: 0; width: 0; border-left: 2px solid var(--el-color-danger); z-index: 2; opacity: 0.7; }

/* 事件行 */
.brow-events { position: absolute; top: 0; left: 0; right: 0; height: 36px; background: var(--el-color-primary-light-9); border-bottom: 1px solid var(--el-border-color-lighter); }
.ev-pin { position: absolute; top: 6px; width: 20px; height: 20px; cursor: pointer; display: flex; align-items: center; justify-content: center; }
.ev-pin span { width: 18px; height: 18px; border-radius: 50%; color: #fff; font-size: 10px; font-weight: 700; display: flex; align-items: center; justify-content: center; box-shadow: 0 1px 4px #0003; transition: transform 0.15s; }
.ev-pin:hover span { transform: scale(1.25); }
.ev-pin.done span { opacity: 0.4; }

.brow { position: absolute; left: 0; right: 0; height: 34px; border-bottom: 1px solid var(--el-border-color-extra-light); box-sizing: border-box; }
.brow.group { background: #8881; }
.span { position: absolute; top: 15px; height: 4px; background: var(--el-text-color-placeholder); border-radius: 2px; }
.bar { position: absolute; top: 8px; height: 18px; border-radius: 4px; color: #fff; font-size: 11px; line-height: 18px; padding: 0 5px; box-sizing: border-box; overflow: hidden; white-space: nowrap; cursor: pointer; z-index: 1; }
.bar:hover { filter: brightness(1.1); box-shadow: 0 1px 6px #0003; }
.baseline { position: absolute; top: 28px; height: 0; border-top: 2px dashed var(--el-text-color-secondary); }
.late { position: absolute; top: 12px; height: 10px; background: repeating-linear-gradient(45deg, var(--el-color-danger), var(--el-color-danger) 4px, var(--el-color-danger-light-5) 4px, var(--el-color-danger-light-5) 8px); border-radius: 0 3px 3px 0; }
.node { position: absolute; top: 3px; width: 8px; height: 8px; transform: rotate(45deg); background: var(--el-bg-color); border: 2px solid var(--el-color-primary); z-index: 2; }
.node.done { background: var(--el-color-success); border-color: var(--el-color-success); }
.node.miss { border-color: var(--el-color-danger); }
.point { position: absolute; top: 28px; width: 4px; height: 4px; border-radius: 50%; background: var(--el-color-primary); z-index: 2; }
.fail { position: absolute; top: 6px; width: 10px; color: var(--el-color-danger); font-weight: bold; font-style: normal; font-size: 14px; line-height: 20px; z-index: 3; }

.card { position: fixed; z-index: 3000; width: 280px; background: var(--el-bg-color-overlay); border: 1px solid var(--el-border-color-light); box-shadow: 0 4px 16px #0002; border-radius: 8px; padding: 10px 12px; line-height: 1.8; pointer-events: none; }
.ct { font-weight: 600; margin-bottom: 2px; }
.st { color: #fff; padding: 0 6px; border-radius: 8px; font-size: 11px; }
.red { color: var(--el-color-danger); }
.ok  { color: var(--el-color-success); }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
