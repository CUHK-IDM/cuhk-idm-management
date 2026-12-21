<script setup>
// 甘特图（9.1 ②）：按需求分组，内部安排在最后；只读，不支持拖拽改期。
import { ref, computed } from 'vue'
import dayjs from 'dayjs'
import { STATUS, day, full } from './core'
const props = defineProps({
  tasks: { type: Array, default: () => [] },
  requirements: { type: Array, default: () => [] },
  scale: { type: String, default: 'week' }
})
const emit = defineEmits(['open'])
const ROW = 34
const px = computed(() => (props.scale === 'week' ? 32 : 8))
const start = (t) => dayjs(t.planned_start || t.created_time).startOf('day')
const end = (t) => dayjs(t.due_time || t.planned_start || t.created_time)
const range = computed(() => {
  const today = dayjs().startOf('day')
  let a = today.subtract(3, 'day')
  let b = today.add(10, 'day')
  for (const t of props.tasks) {
    if (start(t).isBefore(a)) a = start(t)
    if (end(t).isAfter(b)) b = end(t)
    if (t.baseline_due && dayjs(t.baseline_due).isAfter(b)) b = dayjs(t.baseline_due)
  }
  a = a.subtract(1, 'day').startOf('day')
  b = b.add(3, 'day').startOf('day')
  return { a, days: Math.min(b.diff(a, 'day') + 1, 400) }
})
const x = (v) => (dayjs(v).diff(range.value.a, 'minute') / 1440) * px.value
const width = computed(() => range.value.days * px.value)
const days = computed(() => Array.from({ length: range.value.days }, (_, i) => range.value.a.add(i, 'day')))
const months = computed(() => {
  const out = []
  days.value.forEach((d, i) => {
    const key = d.format('YYYY年M月')
    if (!out.length || out[out.length - 1].key !== key) out.push({ key, left: i * px.value, width: 0 })
    out[out.length - 1].width += px.value
  })
  return out
})
const todayX = computed(() => x(dayjs()))
// 分组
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
// 悬停卡片
const hover = ref(null)
const pos = ref({ x: 0, y: 0 })
function enter(e, t) {
  hover.value = t
  move(e)
}
function move(e) {
  pos.value = { x: Math.min(e.clientX + 14, window.innerWidth - 300), y: e.clientY + 14 }
}
const isWeekend = (d) => d.day() === 0 || d.day() === 6
</script>
<template>
  <div class="gantt">
    <div class="left">
      <div class="lhead">任务</div>
      <div v-for="(l, i) in lines" :key="i" class="lrow" :class="l.type">
        <template v-if="l.type === 'group'">
          <b :title="l.g.name">{{ l.g.code ? l.g.code + ' ' : '' }}{{ l.g.name }}</b><span class="n">{{ l.g.tasks.length }}</span>
        </template>
        <template v-else>
          <a href="javascript:;" :title="l.t.name" @click="emit('open', l.t)">{{ l.t.name }}</a>
          <span class="owner">{{ l.t.owner_name }}</span>
        </template>
      </div>
    </div>
    <div class="right">
      <div class="canvas" :style="{ width: width + 'px' }">
        <div class="thead">
          <div class="months">
            <span v-for="m in months" :key="m.key" :style="{ left: m.left + 'px', width: m.width + 'px' }">{{ m.key }}</span>
          </div>
          <div class="days">
            <span v-for="(d, i) in days" :key="i" :class="{ we: isWeekend(d) }" :style="{ left: i * px + 'px', width: px + 'px' }">{{ scale === 'week' || d.date() === 1 || d.day() === 1 ? d.date() : '' }}</span>
          </div>
        </div>
        <div class="body" :style="{ height: lines.length * ROW + 'px' }">
          <template v-if="scale === 'week'">
            <i v-for="(d, i) in days" v-show="isWeekend(d)" :key="i" class="we-col" :style="{ left: i * px + 'px', width: px + 'px' }" />
          </template>
          <i class="today" :style="{ left: todayX + 'px' }" title="今天" />
          <div v-for="(l, i) in lines" :key="i" class="brow" :class="l.type" :style="{ top: i * ROW + 'px' }">
            <i v-if="l.type === 'group'" class="span" :style="groupSpan(l.g)" />
            <template v-else>
              <i
                v-if="l.t.baseline_due && l.t.delay_days > 0"
                class="baseline"
                :style="{ left: x(start(l.t)) + 'px', width: Math.max(2, x(l.t.baseline_due) - x(start(l.t))) + 'px' }" />
              <div class="bar" :style="bar(l.t)" @mouseenter="enter($event, l.t)" @mousemove="move" @mouseleave="hover = null" @click="emit('open', l.t)">
                <span v-if="scale === 'week'">{{ l.t.code }}</span>
              </div>
              <i v-if="lateBar(l.t)" class="late" :style="lateBar(l.t)" />
              <i
                v-for="n in l.t.nodes"
                :key="n.id"
                class="node"
                :class="{ done: n.done_at, miss: !n.done_at && dayjs(n.planned_date).isBefore(dayjs(), 'day') }"
                :style="{ left: x(dayjs(n.planned_date).hour(12)) - 5 + 'px' }"
                :title="'节点：' + n.name + (n.done_at ? '（已完成 ' + day(n.done_at) + '）' : '（计划 ' + day(n.planned_date) + '）')" />
              <i v-for="(pt, k) in l.t.points" :key="'p' + k" class="point" :style="{ left: x(pt.created_at) - 2 + 'px' }" :title="pt.nickname + '：' + pt.content" />
              <i v-for="f in l.t.fails" :key="'f' + f.round_no" class="fail" :style="{ left: x(f.concluded_at) - 5 + 'px' }" :title="'第 ' + f.round_no + ' 轮测试不通过'">×</i>
            </template>
          </div>
        </div>
      </div>
    </div>
    <div v-if="hover" class="card" :style="{ left: pos.x + 'px', top: pos.y + 'px' }">
      <div class="ct">{{ hover.code }} {{ hover.name }}</div>
      <div><span class="st" :style="{ background: STATUS[hover.status]?.color }">{{ STATUS[hover.status]?.name }}</span> {{ hover.owner_name }}</div>
      <div>计划：{{ hover.planned_start ? day(hover.planned_start) : day(hover.created_time) + '（创建）' }} → {{ full(hover.due_time) }}</div>
      <div v-if="hover.delay_days > 0">基线截止 {{ full(hover.baseline_due) }}，已调整 {{ hover.delay_days }} 天</div>
      <div v-if="hover.overdue_days > 0" class="red">已延期 {{ hover.overdue_days }} 天</div>
      <div v-if="hover.node_total">节点 {{ hover.node_done }}/{{ hover.node_total }}，进展 {{ hover.progress_count }} 条</div>
      <div v-if="hover.test_round">测试 {{ hover.test_round }} 轮{{ hover.tester_name ? '，测试人 ' + hover.tester_name : '' }}</div>
    </div>
  </div>
</template>
<style scoped>
.gantt { display: flex; border: 1px solid var(--el-border-color-lighter); border-radius: 8px; overflow: hidden; font-size: 12px; position: relative; }
.left { width: 240px; flex: none; border-right: 1px solid var(--el-border-color-lighter); background: var(--el-bg-color); position: sticky; left: 0; z-index: 3; }
.lhead { height: 44px; line-height: 44px; padding: 0 12px; font-weight: 600; border-bottom: 1px solid var(--el-border-color-lighter); position: sticky; top: 0; background: var(--el-fill-color-light); z-index: 2; }
.lrow { height: 34px; display: flex; align-items: center; gap: 6px; padding: 0 10px 0 20px; border-bottom: 1px solid var(--el-border-color-extra-light); box-sizing: border-box; }
.lrow.group { padding-left: 10px; background: var(--el-fill-color-lighter); }
.lrow b, .lrow a { flex: 1; min-width: 0; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.lrow a { color: var(--el-text-color-primary); text-decoration: none; }
.lrow a:hover { color: var(--el-color-primary); }
.n, .owner { color: var(--el-text-color-secondary); flex: none; }
.right { flex: 1; overflow-x: auto; overflow-y: visible; }
.canvas { position: relative; }
.thead { height: 44px; position: sticky; top: 0; z-index: 2; background: var(--el-fill-color-light); border-bottom: 1px solid var(--el-border-color-lighter); }
.months, .days { position: relative; height: 22px; }
.months span, .days span { position: absolute; top: 0; height: 22px; line-height: 22px; text-align: center; box-sizing: border-box; overflow: hidden; white-space: nowrap; }
.months span { border-left: 1px solid var(--el-border-color-lighter); text-align: left; padding-left: 6px; font-weight: 600; }
.days span { color: var(--el-text-color-secondary); font-size: 11px; }
.days span.we { color: var(--el-text-color-placeholder); }
.body { position: relative; }
.we-col { position: absolute; top: 0; bottom: 0; background: var(--el-fill-color-lighter); }
.today { position: absolute; top: 0; bottom: 0; width: 0; border-left: 2px solid var(--el-color-danger); z-index: 2; opacity: 0.7; }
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
</style>
