<script setup>
import EventBrief from './EventBrief.vue'
import MeetingDocuments from './MeetingDocuments.vue'
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import Page from '@/delivery/Layout.vue'
import Gantt from './Gantt.vue'
import MilestoneEditor from './MilestoneEditor.vue'
import MilestoneFiles from './MilestoneFiles.vue'
import { timeline, kinds, managesEvents } from './milestones'
import { api, changed, useLive, useMe, STATUS } from './core'

const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const root = '/projects/' + p + '/milestones'
const me = useMe()
const canManage = computed(() => managesEvents(me.value))
const selected = ref(null)
const viewing = ref(null)
const data = ref(null)
const loading = ref(false)
const failed = ref(false)
const sprintId = ref(route.query.sprint || 'ALL')
const teamId = ref('')
const activeSprint = computed(() => data.value?.sprints.find(s => s.id === sprintId.value))
const tasks = computed(() => (data.value?.tasks || []).filter(t =>
  (!activeSprint.value || t.sprint_id === sprintId.value || !t.sprint_id) && (!teamId.value || t.team_id === teamId.value)))
const events = computed(() => (data.value?.events || []).filter(e => !activeSprint.value || !e.sprint_id || e.sprint_id === sprintId.value))
const preview = computed(() => data.value?.events.find(e => e.id === viewing.value))
const stats = computed(() => {
  const counts = { TODO:0, DEV:0, TEST:0, WAIT_ARCHIVE:0, ARCHIVED:0 }
  for (const t of tasks.value) counts[['WAIT_TEST','TESTING'].includes(t.status) ? 'TEST' : t.status]++
  return Object.entries(counts).filter(([,n]) => n).map(([key,n]) => ({
    n, key, name: ({ TEST:'测试中', ARCHIVED:'已完成' })[key] || STATUS[key].name,
    color: STATUS[key === 'TEST' ? 'TESTING' : key].color
  }))
})
const done = computed(() => tasks.value.filter(t => t.status === 'ARCHIVED').length)
const late = computed(() => tasks.value.filter(t => t.overdue_days > 0).length)
const percent = computed(() => tasks.value.length ? Math.round(100*done.value/tasks.value.length) : 0)
watch(canManage, allowed => { if (!allowed) selected.value = null })
let eventToOpen = route.query.event
let request = 0
async function load() {
  const seq = ++request
  loading.value = true
  try {
    const getPage = afterId => api.get('/projects/' + p + '/timeline', {afterId})
    const [result, board] = await Promise.all([getPage('0'),api.get(root)])
    if (seq !== request) return
    let cursor = result.nextAfterId
    while (cursor) {
      const page = await getPage(cursor)
      if (seq !== request) return
      result.tasks.push(...page.tasks)
      cursor = page.nextAfterId
    }
    // 排期保留撤下的事件，图文和附件只使用当前用户在大事记中可读的内容。
    const stories = new Map(timeline(board).filter(n => !n.sprint).map(n => [n.id,n]))
    const events = result.events.map(e => stories.get(e.id) || {
      id:e.id, name:e.name, kind:e.event_type, sprint_id:e.sprint_id, plan_day:e.planned_date,
      date:e.done_at || e.planned_date, actual_day:e.done_at, state:e.done_at ? '已完成' : '计划中',
      hidden:true, photos:[], files:[]
    })
    data.value = { ...result, events, today:board.today }
    if (!activeSprint.value) sprintId.value = 'ALL'
    if (teamId.value && !result.teams.some(t => t.id === teamId.value)) teamId.value = ''
    failed.value = false
    if (eventToOpen) {
      const item = events.find(e => e.id === eventToOpen)
      if (item && canManage.value) selected.value = item
      else if (item) viewing.value = item.id
      else ElMessage.info('项目事件已移除')
      eventToOpen = null
    }
  } catch {
    if (seq === request) failed.value = true
  } finally {
    if (seq === request) loading.value = false
  }
}
function changeSprint() {
  router.replace({query:{...route.query,sprint:activeSprint.value?.id}})
}
function createEvent() {
  selected.value = {kind:'MEETING',plan_day:data.value.today,sprint_id:activeSprint.value?.id || null,photos:[],files:[]}
}
function editEvent() {
  selected.value = preview.value
  viewing.value = null
}
async function eventSaved() {
  selected.value = null
  changed()
  await load()
}
async function deleteSelected() {
  const n = selected.value
  if (!await ElMessageBox.confirm('删除「'+n.name+'」？大事记也将移除此事件。','删除事件',{type:'warning'}).then(()=>true,()=>false)) return
  await api.del('/projects/'+p+'/events/'+n.id)
  await eventSaved()
}
const openTask = t => router.replace({ query: { ...route.query, task:t.id } })
load()
useLive(load)
</script>

<template>
  <Page title="项目总览" class="overview-page">
    <template #actions>
      <template v-if="data">
        <el-select v-if="data.sprints.length" v-model="sprintId" aria-label="迭代" style="width:186px" @change="changeSprint">
          <el-option label="全部迭代" value="ALL" />
          <el-option v-for="s in data.sprints" :key="s.id" :label="s.name" :value="s.id" />
        </el-select>
        <el-select v-if="data.teams.length" v-model="teamId" clearable placeholder="全部小组" aria-label="小组" style="width:136px">
          <el-option v-for="t in data.teams" :key="t.id" :label="t.name" :value="t.id"/>
        </el-select>
        <el-button v-if="canManage" type="primary" icon="Plus" @click="createEvent">添加事件</el-button>
      </template>
    </template>
    <el-alert v-if="failed" type="warning" :closable="false">
      时间线加载失败{{ data ? '，当前显示上次结果' : '' }} <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>
    <template v-if="data">
      <div class="metrics">
        <div class="completion">
          <strong>{{ percent }}<small>%</small></strong>
          <div><b>任务完成度</b><span>已完成 {{ done }} / {{ tasks.length }} 项</span></div>
        </div>
        <div class="split">
          <div class="track"><i v-for="s in stats" :key="s.key" :style="{flex:s.n,background:s.color}" /></div>
          <div class="legend">
            <span v-for="s in stats" :key="s.key"><i :style="{background:s.color}"/>{{ s.name }} <b>{{ s.n }}</b></span>
            <span v-if="!stats.length">当前范围还没有任务</span>
          </div>
        </div>
        <span v-if="late" class="overdue">
          <el-icon><Clock/></el-icon>{{ late }} 项延期
        </span>
      </div>
      <Gantt :tasks="tasks" :events="events" :data="data" :root="root"
        @open="openTask" @open-event="viewing=$event.id" />
      <el-dialog v-if="preview" :model-value="true" :title="(kinds[preview.kind] || '项目事件')+'详情'" width="min(680px,94vw)" align-center append-to-body @close="viewing=null">
        <article class="event-detail">
          <h2>{{ preview.name }}</h2>
          <div class="event-info">
            <el-icon><Calendar/></el-icon>
            <time>{{ preview.actual_day || preview.plan_day }}</time>
            <span v-if="preview.actual_day && preview.actual_day !== preview.plan_day">原计划 {{ preview.plan_day }}</span>
            <el-tag :type="preview.actual_day ? 'success' : 'info'" size="small">{{ preview.state }}</el-tag>
          </div>
          <small v-if="preview.related">{{ preview.related }}</small>
          <el-tag v-if="preview.hidden" type="info" size="small">已从大事记撤下</el-tag>
          <p v-if="preview.summary"><EventBrief :text="preview.summary"/></p>
          <p v-if="preview.notes && preview.summary!==preview.notes"><EventBrief :text="preview.notes"/></p>
          <el-image v-for="(id,j) in preview.photos" :key="id" fit="cover" :src="'/api'+root+'/photos/'+id" :alt="preview.name+' · '+(j+1)" :preview-src-list="preview.photos.map(f=>'/api'+root+'/photos/'+f)" :initial-index="j" preview-teleported />
          <MeetingDocuments v-if="!preview.hidden && ['MEETING','TRAINING','REVIEW'].includes(preview.kind)"
            :key="preview.id" :node="preview" :allow-add="me.can.formal" @saved="load" />
          <MilestoneFiles :root="root" :files="preview.files"/>
          <a v-if="preview.demo_url" :href="preview.demo_url" target="_blank" rel="noopener noreferrer">查看演示 ↗</a>
        </article>
        <template #footer>
          <el-button @click="viewing=null">关闭</el-button>
          <el-button v-if="canManage" type="primary" @click="editEvent">编辑</el-button>
        </template>
      </el-dialog>
      <MilestoneEditor v-if="selected && canManage" :node="selected" :root="root" :today="data.today"
        :sprints="data.sprints" :manager="canManage" @saved="eventSaved" @manage="deleteSelected" @close="selected=null" />
    </template>
    <el-skeleton v-else-if="loading" :rows="10" animated />
  </Page>
</template>

<style scoped>
.overview-page > :deep(header) {margin-bottom:18px}
.metrics,.completion,.legend,.legend span,.overdue,.track {display:flex;align-items:center}
.metrics {border:1px solid var(--line);border-radius:14px;padding:17px 23px;gap:30px;margin-bottom:18px;background:var(--el-bg-color)}
.completion {gap:15px;flex-shrink:0}
.completion strong {font-size:34px;line-height:1.2;letter-spacing:-1px;color:var(--el-color-primary)}
.completion small {font-size:19px;margin-left:2px}
.completion b {font-size:14px}
.completion span {display:block;color:var(--muted);font-size:12px;margin-top:3px}
.split {flex:1}
.track {gap:3px;height:8px;border-radius:8px;overflow:hidden;background:var(--well)}
.track i {height:100%;min-width:3px}
.legend {gap:6px 22px;flex-wrap:wrap;margin-top:10px;font-size:12px;color:var(--muted)}
.legend span,.overdue {gap:6px}
.legend i {width:8px;height:8px;border-radius:3px}
.legend b {color:var(--el-text-color-primary);font-variant-numeric:tabular-nums}
.overdue {flex-shrink:0;font-size:13px;color:var(--el-color-danger);background:var(--el-color-danger-light-9);padding:7px 12px;border-radius:8px}
.event-detail {overflow-wrap:anywhere;max-height:calc(100dvh - 184px);overflow-y:auto;padding:0 8px;color:var(--el-text-color-regular)}
.event-info {display:flex;align-items:center;gap:7px;flex-wrap:wrap;font-size:13px;color:var(--el-text-color-regular);border-bottom:1px solid var(--el-border-color-lighter);padding-bottom:14px;margin-bottom:14px}
.event-info .el-tag{margin-left:5px}
.event-detail p {white-space:pre-wrap;line-height:1.8;margin:10px 0;font-size:15px}
.event-detail h2 {font-size:21px;line-height:1.45;margin:0 0 9px;color:var(--el-text-color-primary)}
.event-detail :deep(.event-line:has(.event-label)){display:grid;grid-template-columns:6em minmax(0,1fr);align-items:start}
.event-detail :deep(.event-line:has(.event-label) ~ .event-line:not(:has(.event-label))){padding-left:6em}
@media(max-width:570px){
  .event-detail{padding:0 2px}
  .event-detail :deep(.event-line:has(.event-label)){display:block}
  .event-detail :deep(.event-label){display:block}
  .event-detail :deep(.event-line:has(.event-label) ~ .event-line:not(:has(.event-label))){padding-left:0}
}
.event-detail small {color:var(--el-text-color-secondary)}
.event-detail .el-image {width:112px;height:80px;border-radius:8px;margin:12px 8px 6px 0}
@media(max-width:900px){.metrics{gap:15px;flex-wrap:wrap;padding:14px}.split{order:3;flex-basis:100%}.overdue{margin-left:auto}.legend{gap:7px 14px}}
</style>
