<script setup>
import { ref, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import Page from '@/delivery/Layout.vue'
import TaskForm from './TaskForm.vue'
import BoardCard from './BoardCard.vue'
import { api, useMe, useLive, boardIntent, isGeneral, taskStatus, plain } from './core'
import { useFinishGeneral } from './finishGeneral'

const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const me = useMe()
const data = ref({ sprints: [], tasks: [], teams: [] })
const loading = ref(false)
const sprintId = ref(route.query.sprint || '')
const preferredGroup = ref(localStorage.getItem('v3.board.group') || 'none')
const mode = ref(['GENERAL','DEVELOPMENT'].includes(route.query.mode) ? route.query.mode : 'ALL')
const views = computed(() => ({
  none: '按状态', owner: '按负责人', team: '按小组',
  ...(mode.value !== 'GENERAL' && me.value.menus.includes('requirements') ? { requirement: '按需求' } : {})
}))
const group = computed({
  get: () => Object.hasOwn(views.value, preferredGroup.value) ? preferredGroup.value : 'none',
  set: value => { preferredGroup.value = value }
})
const modes = { ALL: '全部', GENERAL: '事务任务', DEVELOPMENT: '开发任务' }
const allArchived = ref(false)
const blank = () => ({ owner:'', team:'', keyword:'', mine:false, risk:false })
const filter = ref(blank())
const expanded = ref(false)
const creating = ref(false)
const initialOwner = ref('')
watch(preferredGroup, v => localStorage.setItem('v3.board.group', v))
let request = 0
async function load() {
  const seq = ++request
  loading.value = true
  try {
    const result = await api.get('/projects/' + p + '/board', { sprintId: sprintId.value || undefined, allArchived: allArchived.value || undefined })
    if (seq !== request) return
    data.value = result
    if (!sprintId.value) sprintId.value = result.sprintId || 'ALL'
  } finally {
    if (seq === request) loading.value = false
  }
}
load()
useLive(load)
const {finish,finishing} = useFinishGeneral(load)
function changeSprint() {
  router.replace({ query: { ...route.query, sprint: sprintId.value } })
  filter.value.owner = ''
  load()
}
function create(owner = '') {
  initialOwner.value = owner
  creating.value = true
}
const stages = [
  { key:'TODO', name:'未开始', has:['TODO'], tone:'#74859c' },
  { key:'DEV', name:'执行中', has:['DEV'], tone:'#3479de' },
  { key:'TEST', name:'测试中', has:['WAIT_TEST','TESTING'], tone:'#8562ce' },
  { key:'WAIT_ARCHIVE', name:'待归档', has:['WAIT_ARCHIVE'], tone:'#d08a27' },
  { key:'ARCHIVED', name:'已完成', has:['ARCHIVED'], tone:'#0c9d81' }
]
const owners = computed(() => [...new Map(data.value.tasks.filter(t => t.owner_id).map(t => [t.owner_id,t.owner_name]))])
const filtered = computed(() => {
  const f = filter.value
  const kw = f.keyword.trim().toLowerCase()
  return data.value.tasks.filter(t =>
    (!f.owner || t.owner_id === f.owner) && (!f.team || t.team_id === f.team) &&
    (!f.mine || [t.owner_id,t.tester_id,...(t.collaborator_ids || [])].includes(me.value.userId)) &&
    (!f.risk || t.overdue_days > 0 || t.blocked || t.stale_days > 0) &&
    (!kw || [t.code,t.name,t.owner_name,plain(t.description_preview),plain(t.progress_preview)].join(' ').toLowerCase().includes(kw)))
})
const byMode = key => key === 'ALL' ? filtered.value : filtered.value.filter(t => key === t.task_mode)
const shown = computed(() => byMode(mode.value))
const colors = ['#108c85','#526bc3','#a85887','#b87b30','#497aa5','#7853b2']
const columns = computed(() => {
  if (group.value === 'none') {
    return stages.filter(c => me.value.menus.includes('cases') && mode.value !== 'GENERAL' || !['TEST','WAIT_ARCHIVE'].includes(c.key)).map(c => ({
      ...c, name: me.value.menus.includes('cases') && c.key === 'ARCHIVED' && mode.value === 'DEVELOPMENT' ? '已归档' : c.name,
      tasks:shown.value.filter(t => c.has.includes(t.status))
    }))
  }
  const groups = new Map()
  for (const t of shown.value) {
    const [key, name] = group.value === 'owner' ? [t.owner_id,t.owner_name || '待分配']
      : group.value === 'team' ? [t.team_id,t.team_name || '未分组']
      : [t.requirement_id || t.task_mode,t.requirement_name || (isGeneral(t) ? '事务任务' : '内部开发')]
    if (!groups.has(key)) groups.set(key,{key, name, tasks:[], tone:colors[groups.size % colors.length]})
    groups.get(key).tasks.push(t)
  }
  return [...groups.values()]
})
const dragging = ref(null)
const over = ref('')
const open = (t, intent) => router.replace({ query: { ...route.query, task:t.id, ...(intent ? { intent } : {}) } })
const target = (t,c) => group.value === 'none' && boardIntent(t.status,c.key,t.direct_finish ? 'GENERAL' : t.task_mode)
function dragStart(e,t) {
  if (group.value !== 'none') return e.preventDefault()
  dragging.value = t
  e.dataTransfer.effectAllowed = 'move'
  e.dataTransfer.setData('text/plain', t.id)
}
function dragEnd() { dragging.value = null; over.value = '' }
function drop(c) {
  const t = dragging.value
  dragEnd()
  if (!t) return
  const intent = target(t,c)
  if (!intent) return ElMessage.info('「' + taskStatus(t) + '」不能直接移到「' + c.name + '」，请在任务详情中操作')
  if (intent === 'finish') return t.can_finish ? finish(t) : ElMessage.warning('当前没有完成此任务的权限')
  open(t,intent)
}
</script>
<template>
  <Page class="work-board" title="看板" :caption="me.menus.includes('cases') ? '事务任务可直接完成，开发任务通过测试后归档。' : '按状态或负责人跟进任务，办妥后直接完成。'">
    <template #actions>
      <el-button v-if="data.canCreate" type="primary" icon="Plus" @click="create()">新建任务</el-button>
    </template>
    <div class="switches">
      <div class="types">
        <button v-for="(name,k) in modes" :key="k" :aria-pressed="mode===k" @click="mode=k">{{ name }} <span>{{ byMode(k).length }}</span></button>
      </div>
      <div class="views">
        <button v-for="(name,k) in views" :key="k" :aria-pressed="group===k" @click="group=k">{{ name }}</button>
      </div>
    </div>
    <div class="bar">
      <el-input v-model="filter.keyword" clearable placeholder="搜索任务、描述或进展" prefix-icon="Search" aria-label="搜索任务" />
      <el-select v-if="data.sprints.length" v-model="sprintId" aria-label="所属迭代" @change="changeSprint">
        <el-option label="全部迭代" value="ALL" />
        <el-option v-for="s in data.sprints" :key="s.id" :label="s.name+(s.state==='ACTIVE'?' · 当前':'')" :value="s.id"/>
      </el-select>
      <el-select v-model="filter.owner" aria-label="负责人" clearable placeholder="全部负责人">
        <el-option v-for="[id,name] in owners" :key="id" :label="name" :value="id" />
      </el-select>
      <el-checkbox v-model="filter.mine">与我相关</el-checkbox>
      <el-button text icon="Filter" :type="expanded || filter.team || filter.risk || allArchived ? 'primary' : 'default'" @click="expanded=!expanded">更多筛选</el-button>
      <span class="meta-note">{{ group==='none' ? '拖动卡片切换状态' : '点击卡片查看详情' }} · {{ allArchived ? '全部完成记录' : '保留近 7 天完成记录' }}</span>
    </div>
    <div v-if="expanded" class="bar extra">
      <el-select v-if="data.teams?.length" v-model="filter.team" clearable placeholder="全部小组">
        <el-option v-for="o in data.teams" :key="o.id" :label="o.name" :value="o.id"/>
      </el-select>
      <el-checkbox v-model="filter.risk">只看有风险</el-checkbox>
      <el-checkbox v-model="allArchived" @change="load">显示全部已完成</el-checkbox>
      <el-button link @click="filter=blank();allArchived=false;load()">清空筛选</el-button>
    </div>
    <div class="board" v-loading="loading && !data.tasks.length" :class="{grouped:group!=='none'}">
      <div class="sheet" :style="{'--cols':columns.length || 1}">
        <div class="row head">
          <div v-for="c in columns" :key="c.key" class="col-head" :style="{'--tone':c.tone}">
            <span v-if="group==='owner'" class="initial">{{ c.name.slice(-1) }}</span><i v-else/>
            <b>{{ c.name }}</b><span class="num">{{ c.tasks.length }}</span>
            <button v-if="data.canCreate && (group==='owner' || c.key==='TODO')" :aria-label="'添加任务 · '+c.name" @click="create(group==='owner' ? c.key : '')"><el-icon><Plus/></el-icon></button>
          </div>
        </div>
        <div class="row">
          <div v-for="c in columns" :key="c.key" class="cell" :class="{over:over===c.key,can:dragging && target(dragging,c)}"
            @dragover.prevent="over=dragging && target(dragging,c)?c.key:''" @dragleave="over=''" @drop.prevent="drop(c)">
            <BoardCard v-for="t in c.tasks" :key="t.id" :task="t" :show-status="group!=='none' || c.key==='TEST'"
              :finishing="finishing.has(t.id)" :draggable="group==='none'" @dragstart="dragStart($event,t)" @dragend="dragEnd" @open="open(t)" @finish="finish(t)" />
            <div v-if="!c.tasks.length" class="empty"><el-icon><Tickets/></el-icon>暂无任务</div>
          </div>
        </div>
      </div>
      <el-empty v-if="!loading && !columns.length" description="没有符合条件的任务" />
    </div>
    <TaskForm v-model="creating" :sprint-id="sprintId!=='ALL'?sprintId:''" :initial-owner="initialOwner"
      :initial-mode="mode==='DEVELOPMENT'?'DEVELOPMENT':'GENERAL'" @saved="t=>{if(mode!=='ALL') mode=t.task_mode;open(t)}"/>
  </Page>
</template>
<style scoped>
.work-board {display:flex;flex-direction:column;gap:15px}
.work-board > :deep(header){margin-bottom:0}
.switches,.bar,.views,.types,.col-head,.col-head button {display:flex;align-items:center;gap:10px}
.switches,.bar {flex-wrap:wrap}
.switches {justify-content:space-between;border-bottom:1px solid var(--line);padding-bottom:10px}
button {font:inherit;cursor:pointer;border:0;background:transparent;color:var(--el-text-color-regular)}
.views {background:var(--el-fill-color);padding:4px;border-radius:9px;gap:2px}
.views button,.types button {padding:7px 13px;border-radius:7px;font-size:13px;white-space:nowrap}
.views button[aria-pressed=true] {background:var(--el-bg-color);box-shadow:0 1px 4px #16294218;color:var(--el-color-primary);font-weight:600}
.types {gap:5px}
.types button {font-size:14px;font-weight:550;padding:8px 11px}
.types button[aria-pressed=true] {background:var(--el-color-primary-light-9);color:var(--el-color-primary)}
.types span {margin-left:5px;font-size:12px;font-variant-numeric:tabular-nums}
.bar .el-input {max-width:220px}
.bar .el-select {width:168px}
.bar .el-checkbox {margin:0 4px}
.meta-note {margin-left:auto;color:var(--muted);font-size:12px}
.board {flex:1;min-height:350px;overflow:auto;scrollbar-width:thin}
.sheet {min-width:calc(var(--cols) * 224px);min-height:100%;display:flex;flex-direction:column}
.grouped .sheet {min-width:calc(var(--cols) * 278px)}
.row {display:grid;grid-template-columns:repeat(var(--cols),minmax(0,1fr));gap:12px;flex:1}
.grouped .row {grid-template-columns:repeat(var(--cols),minmax(0,370px))}
.head {position:sticky;top:0;z-index:2;flex:none;background:var(--el-bg-color)}
.col-head,.cell {background:var(--well);min-width:0}
.col-head {border-radius:13px 13px 0 0;padding:13px 15px;gap:8px;height:50px;box-sizing:border-box}
.col-head b {white-space:nowrap;text-overflow:ellipsis;overflow:hidden;font-weight:650}
.col-head i:not(.el-icon) {border-radius:50%;width:9px;height:9px;background:var(--tone);box-shadow:0 0 0 4px color-mix(in srgb,var(--tone) 11%,transparent)}
.col-head button {margin-left:auto;padding:4px;font-size:16px}
.col-head button:hover {color:var(--el-color-primary)}
.num {color:var(--muted);background:var(--el-bg-color);padding:2px 7px;font-size:12px;border:1px solid var(--line);border-radius:8px}
.initial {border-radius:8px;background:var(--tone);color:white;padding:5px 7px;font-size:12px}
.cell {border-radius:0 0 12px 12px;padding:2px 9px 12px}
.cell.can {background:var(--el-color-primary-light-9)}
.cell.over {outline:2px dashed var(--el-color-primary);outline-offset:-3px}
.empty {display:flex;justify-content:center;align-items:center;gap:5px;color:var(--muted);font-size:12px;margin:12px 2px;padding:18px 0;border:1px dashed var(--el-border-color);border-radius:8px}
@media(max-width:760px){.views button,.types button{font-size:12px;padding:7px 8px}.bar .el-input{max-width:100%}.bar .el-select{width:46%}.meta-note{display:none}.sheet{min-width:calc(var(--cols) * 276px)}.work-board{gap:9px}}
</style>
