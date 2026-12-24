<script setup>
// 看板（9.4）：未开始 / 执行中 / 测试中（待测试、测试中）/ 待归档 / 已归档。
// 拖拽只做合法的下一步，并打开任务详情里的对应操作；所有校验在服务端。
import { ref, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import Page from '@/delivery/Layout.vue'
import TaskForm from './TaskForm.vue'
import { api, useMe, useLive, STATUS, PRIORITY, flags, day, boardIntent, codeLabel } from './core'
const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const me = useMe()
const data = ref({ sprints: [], tasks: [], teams: [] })
const loading = ref(false)
const sprintId = ref(route.query.sprint || '')
const allArchived = ref(false)
const group = ref(localStorage.getItem('v3.board.group') || 'none')
const filter = ref({ owner: '', team: '', keyword: '', mine: false, risk: false })
const creating = ref(false)
watch(group, (v) => localStorage.setItem('v3.board.group', v))

async function load() {
  loading.value = true
  try {
    data.value = await api.get('/projects/' + p + '/board', { sprintId: sprintId.value || undefined, allArchived: allArchived.value || undefined })
    if (!sprintId.value) sprintId.value = data.value.sprintId || ''
  } finally {
    loading.value = false
  }
}
load()
useLive(load)
function changeSprint() {
  router.replace({ query: { ...route.query, sprint: sprintId.value } })
  load()
}

const COLUMNS = [
  { key: 'TODO', name: '未开始', has: ['TODO'] },
  { key: 'DEV', name: '执行中', has: ['DEV'] },
  { key: 'TEST', name: '测试中', has: ['WAIT_TEST', 'TESTING'] },
  { key: 'WAIT_ARCHIVE', name: '待归档', has: ['WAIT_ARCHIVE'] },
  { key: 'ARCHIVED', name: '已归档', has: ['ARCHIVED'] }
]
const owners = computed(() => {
  const m = new Map()
  data.value.tasks.forEach((t) => t.owner_id && m.set(t.owner_id, t.owner_name))
  return [...m].map(([id, name]) => ({ id, name }))
})
const shown = computed(() => {
  const f = filter.value
  const kw = f.keyword.trim().toLowerCase()
  return data.value.tasks.filter(
    (t) =>
      (!f.owner || t.owner_id === f.owner) &&
      (!f.team || t.team_id === f.team) &&
      (!f.mine || [t.owner_id, t.tester_id, ...(t.collaborator_ids || [])].includes(me.value.userId)) &&
      (!f.risk || t.overdue_days > 0 || t.blocked || t.stale_days > 0) &&
      (!kw || (t.code + ' ' + t.name).toLowerCase().includes(kw))
  )
})
const lanes = computed(() => {
  const key = {
    none: () => '',
    owner: (t) => t.owner_name || '未指定负责人',
    requirement: (t) => (t.internal ? '内部安排' : t.requirement_name || '内部安排'),
    team: (t) => t.team_name || '未分组'
  }[group.value]
  const m = new Map()
  for (const t of shown.value) {
    const k = key(t)
    if (!m.has(k)) m.set(k, [])
    m.get(k).push(t)
  }
  const out = [...m].map(([name, tasks]) => ({ name, tasks }))
  out.sort((a, b) => (a.name === '内部安排') - (b.name === '内部安排') || a.name.localeCompare(b.name, 'zh'))
  return out.length ? out : [{ name: '', tasks: [] }]
})
const cell = (lane, col) => lane.tasks.filter((t) => col.has.includes(t.status))
const count = (col) => shown.value.filter((t) => col.has.includes(t.status)).length

// ---------- 打开详情与拖拽 ----------
function open(t, intent) {
  router.replace({ query: { ...route.query, task: t.id, ...(intent ? { intent } : {}) } })
}
const dragging = ref(null)
const over = ref('')
// 只有合法的下一步可以拖入，其余在详情里操作（规则见 rules.js）。
const target = (t, col) => boardIntent(t.status, col.key)
function dragStart(e, t) {
  dragging.value = t
  e.dataTransfer.effectAllowed = 'move'
  e.dataTransfer.setData('text/plain', t.id)
}
function dragOver(e, col) {
  if (!dragging.value) return
  // 始终放行 drop 事件：非法目标在 drop 中提示，而不是静默吞掉拖拽
  e.preventDefault()
  over.value = target(dragging.value, col) ? col.key : ''
}
function drop(e, col) {
  const t = dragging.value
  over.value = ''
  dragging.value = null
  if (!t) return
  const intent = target(t, col)
  if (!intent) return ElMessage.info('「' + STATUS[t.status].name + '」不能直接移到「' + col.name + '」，请在任务详情中操作')
  open(t, intent)
}
function dragEnd() {
  dragging.value = null
  over.value = ''
}
function dueClass(t) {
  if (t.overdue_days > 0) return 'late'
  if (t.due_in_days >= 0) return 'soon'
  return ''
}
</script>
<template>
  <Page title="看板" caption="拖动卡片到下一列会打开对应操作，例如从「执行中」拖到「测试中」即确认完成；也可以点击卡片在详情里操作。">
    <template #actions>
      <el-button v-if="data.canCreate" type="primary" icon="Plus" @click="creating = true">新建任务</el-button>
    </template>
    <div class="delivery-tools board-tools">
      <label class="fld">
        <span>迭代</span>
        <el-select v-model="sprintId" placeholder="选择迭代" @change="changeSprint">
          <el-option label="全部迭代" value="ALL" />
          <el-option v-for="s in data.sprints" :key="s.id" :label="s.name + { ACTIVE: '（进行中）', PLANNED: '（未开始）', ENDED: '（已结束）' }[s.state]" :value="s.id" />
        </el-select>
      </label>
      <label class="fld">
        <span>分组</span>
        <el-select v-model="group">
          <el-option label="不分组" value="none" />
          <el-option label="按负责人" value="owner" />
          <el-option label="按需求" value="requirement" />
          <el-option label="按小组" value="team" />
        </el-select>
      </label>
      <label class="fld">
        <span>负责人</span>
        <el-select v-model="filter.owner" clearable placeholder="全部">
          <el-option v-for="o in owners" :key="o.id" :label="o.name" :value="o.id" />
        </el-select>
      </label>
      <label class="fld" v-if="data.teams?.length">
        <span>小组</span>
        <el-select v-model="filter.team" clearable placeholder="全部">
          <el-option v-for="o in data.teams" :key="o.id" :label="o.name" :value="o.id" />
        </el-select>
      </label>
      <el-input v-model="filter.keyword" clearable placeholder="搜索编号或名称" prefix-icon="Search" style="width: 190px" aria-label="搜索任务" />
      <el-checkbox v-model="filter.mine">只看与我相关</el-checkbox>
      <el-checkbox v-model="filter.risk">只看有风险</el-checkbox>
      <el-checkbox v-model="allArchived" @change="load">显示全部已归档</el-checkbox>
    </div>
    <div class="board" v-loading="loading">
      <div class="row head">
        <div v-if="group !== 'none'" class="lane-name" />
        <div v-for="c in COLUMNS" :key="c.key" class="col-head" :style="{ borderTopColor: STATUS[c.has[0]].color }">
          {{ c.name }} <span class="num">{{ count(c) }}</span>
          <div v-if="c.key === 'ARCHIVED' && !allArchived" class="hint">仅显示最近 7 天</div>
        </div>
      </div>
      <div v-for="lane in lanes" :key="lane.name" class="row">
        <div v-if="group !== 'none'" class="lane-name">
          <b>{{ lane.name }}</b><span class="num">{{ lane.tasks.length }}</span>
        </div>
        <div
          v-for="c in COLUMNS"
          :key="c.key"
          class="cell"
          :class="{ over: over === c.key, can: dragging && target(dragging, c) }"
          @dragover="dragOver($event, c)"
          @dragleave="over = ''"
          @drop="drop($event, c)">
          <template v-for="(t, i) in cell(lane, c)" :key="t.id">
            <div v-if="c.key === 'TEST' && (i === 0 || cell(lane, c)[i - 1].status !== t.status)" class="seg">{{ STATUS[t.status].name }}</div>
            <article
              class="card"
              draggable="true"
              tabindex="0"
              :style="{ borderLeftColor: PRIORITY[t.priority]?.color }"
              @dragstart="dragStart($event, t)"
              @dragend="dragEnd"
              @click="open(t)"
              @keydown.enter="open(t)">
              <div class="top">
                <span class="code">{{ codeLabel(t.code, 'TASK') }}</span>
                <span v-if="t.test_round > 1" class="round">第 {{ t.test_round }} 轮</span>
              </div>
              <div class="name">{{ t.name }}</div>
              <div class="req" :class="{ internal: t.internal || !t.requirement_id }">{{ t.internal || !t.requirement_id ? '内部安排' : t.requirement_name }}</div>
              <div class="tags">
                <el-tag v-for="f in flags(t)" :key="f.text" size="small" :type="f.type" effect="plain">{{ f.text }}</el-tag>
                <el-tag v-if="!t.case_count && ['TODO', 'DEV'].includes(t.status)" size="small" type="warning" effect="plain">无用例</el-tag>
              </div>
              <div class="meta">
                <span class="who"><el-avatar :size="20">{{ (t.owner_name || '?').slice(-2) }}</el-avatar>{{ t.owner_name || '未指定' }}</span>
                <span v-if="['WAIT_TEST', 'TESTING'].includes(t.status) && t.tester_name" class="tester">测：{{ t.tester_name }}</span>
                <span class="due" :class="dueClass(t)">{{ t.status === 'ARCHIVED' ? '归档 ' + day(t.archived_at) : day(t.due_time) }}</span>
              </div>
              <div v-if="t.node_total" class="nodes">
                <i v-for="n in t.node_total" :key="n" :class="{ done: n <= t.node_done }" />
                <span>{{ t.node_done }}/{{ t.node_total }}</span>
              </div>
            </article>
          </template>
          <div v-if="!cell(lane, c).length" class="empty">—</div>
        </div>
      </div>
      <el-empty v-if="!loading && !data.tasks.length" :description="data.sprintId ? '本迭代还没有工作任务' : '还没有迭代，请先在「迭代」中创建'" />
    </div>
    <TaskForm v-model="creating" :sprint-id="sprintId !== 'ALL' ? sprintId : ''" @saved="(t) => open(t)" />
  </Page>
</template>
<style scoped>
.board-tools { gap: 10px 14px; }
.fld { display: inline-flex; align-items: center; gap: 6px; font-size: 13px; color: var(--el-text-color-regular); }
.fld .el-select { width: 150px; }
.board { overflow-x: auto; padding-bottom: 10px; min-height: 200px; }
.row { display: grid; grid-template-columns: repeat(5, minmax(220px, 1fr)); gap: 10px; min-width: 1150px; margin-bottom: 10px; }
.board:has(.lane-name) .row { grid-template-columns: 120px repeat(5, minmax(210px, 1fr)); }
.row.head { position: sticky; top: 0; z-index: 2; background: var(--el-bg-color); margin-bottom: 6px; }
.col-head { border-top: 3px solid; background: var(--el-fill-color-light); border-radius: 6px; padding: 8px 12px; font-weight: 600; font-size: 14px; }
.hint { font-weight: normal; font-size: 12px; color: var(--el-text-color-secondary); }
.num { color: var(--el-text-color-secondary); font-weight: normal; margin-left: 4px; }
.lane-name { font-size: 13px; padding: 8px 4px; word-break: break-all; }
.cell { background: var(--el-fill-color-lighter); border-radius: 8px; padding: 8px; min-height: 80px; border: 2px dashed transparent; transition: border-color 0.15s; }
.cell.can { border-color: var(--el-color-primary-light-5); }
.cell.over { border-color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.seg { font-size: 12px; color: var(--el-text-color-secondary); margin: 4px 2px 6px; }
.empty { color: var(--el-text-color-placeholder); text-align: center; padding-top: 20px; }
.card { background: var(--el-bg-color); border: 1px solid var(--el-border-color-lighter); border-left: 3px solid; border-radius: 7px; padding: 9px 11px; margin-bottom: 8px; cursor: pointer; font-size: 13px; }
.card:hover, .card:focus-visible { box-shadow: 0 2px 10px #0001; outline: none; border-color: var(--el-color-primary-light-5); }
.top { display: flex; justify-content: space-between; color: var(--el-text-color-secondary); font-size: 12px; }
.code { font-family: monospace; }
.round { color: var(--el-color-danger); }
.name { font-weight: 600; margin: 4px 0; line-height: 1.5; word-break: break-all; }
.req { font-size: 12px; color: var(--el-color-primary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.req.internal { color: var(--el-text-color-secondary); }
.tags { display: flex; gap: 4px; flex-wrap: wrap; margin: 6px 0 2px; }
.tags:empty { display: none; }
.meta { display: flex; align-items: center; gap: 8px; margin-top: 6px; font-size: 12px; color: var(--el-text-color-regular); }
.who { display: inline-flex; align-items: center; gap: 4px; }
.who .el-avatar { font-size: 10px; }
.due { margin-left: auto; }
.due.late { color: var(--el-color-danger); font-weight: 600; }
.due.soon { color: var(--el-color-warning); }
.tester { color: #7347c9; }
.nodes { display: flex; align-items: center; gap: 3px; margin-top: 6px; font-size: 11px; color: var(--el-text-color-secondary); }
.nodes i { width: 7px; height: 7px; transform: rotate(45deg); border: 1px solid var(--el-color-primary); }
.nodes i.done { background: var(--el-color-success); border-color: var(--el-color-success); }
.nodes span { margin-left: 4px; }
</style>
