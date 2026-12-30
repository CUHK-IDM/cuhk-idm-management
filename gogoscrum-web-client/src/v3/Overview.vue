<script setup>
// 项目总览（9.1）：① 指标 ② 甘特图 ③ 风险与本周日程 ④ 人员负载与需求进度。
import { ref, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import { ElMessage, ElMessageBox } from 'element-plus'
import {progress} from './resources'
const resources=ref(null)
import Page from '@/delivery/Layout.vue'
import Gantt from './Gantt.vue'
import MilestoneEditor from './MilestoneEditor.vue'
import MilestoneFiles from './MilestoneFiles.vue'
import {timeline,kinds,managesEvents} from './milestones'
import { api, changed, useLive, REQ_STATUS, STATUS, useMe, codeLabel } from './core'
const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const me = useMe()
const canManageEvents = computed(()=>managesEvents(me.value))
const root='/projects/'+p+'/milestones'
const board=ref({nodes:[],stories:[]})
const records=computed(()=>timeline(board.value))
const allEvents=computed(()=>records.value.filter(n=>!n.sprint).reverse())
const selected=ref(null)
watch(canManageEvents,allowed=>{if(!allowed)selected.value=null})
const o = ref(null)
const tl = ref({ tasks: [], requirements: [], teams: [], events: [] })
const sprintId = ref(route.query.sprint || '')
const scale = ref('week')
const teamId = ref('')
const loading = ref(false)
let eventToOpen=route.query.event
async function load() {
  loading.value = true
  try {
    const overview = api.get('/projects/' + p + '/overview', { sprintId: sprintId.value || undefined })
    const [schedule,chronicle,summary]=await Promise.all([
      overview.then(result => {
        o.value = result
        if (!sprintId.value) sprintId.value = result.sprintId || ''
        return api.get('/projects/' + p + '/timeline', { sprintId: sprintId.value || undefined, teamId: teamId.value || undefined })
      }),
      api.get(root),api.get('/projects/'+p+'/resources/prod').catch(()=>null)
    ])
    resources.value=summary?progress(summary.data?.cards):null
    tl.value=schedule
    board.value=chronicle
    if(eventToOpen && canManageEvents.value){
      openEventEdit({id:eventToOpen})
      eventToOpen=null
    }
  } catch {
    router.replace('/projects/' + p + '/board')
  } finally {
    loading.value = false
  }
}

function openEventCreate(){
  selected.value={kind:'MEETING',plan_day:board.value.today,sprint_id:sprintId.value==='ALL'?null:sprintId.value||null,photos:[],files:[]}
}
function openEventEdit(ev){
 if(!canManageEvents.value)return
 const found=allEvents.value.find(n=>n.id===ev.id)
 if(!found)return ElMessage.info('此事件已撤下或数据已更新，请刷新后核对。')
 selected.value=found
}
async function eventSaved(){
 selected.value=null
 changed()
 await load()
}
async function deleteSelected(){
 const n=selected.value
 if(!await ElMessageBox.confirm('删除「'+n.name+'」？大事记也将移除此事件。','删除事件',{type:'warning'}).then(()=>true,()=>false))return
 await api.del('/projects/'+p+'/events/'+n.id)
 await eventSaved()
}
load()
useLive(load)
function changeSprint() {
  router.replace({ query: { ...route.query, sprint: sprintId.value } })
  load()
}
const m = computed(() => o.value?.metrics || {})
const go = (path, query) => router.push({ path: '/projects/' + p + '/' + path, query })
const openTask = (t) => router.replace({ query: { ...route.query, task: t.id } })
function openRisk(r) {
  if (r.target === 'REQUIREMENT') go('requirements/' + r.id)
  else openTask(r)
}
const RISK = {
  OVERDUE: ['延期', 'danger'],
  DESIGN_LATE: ['设计逾期', 'danger'],
  WAIT_ARCHIVE: ['待归档', 'success'],
  REVIEWING: ['待评审', 'warning'],
  BLOCKED: ['阻塞', 'danger'],
  WAIT_TEST: ['待测试', 'warning'],
  NO_CASE: ['缺用例', 'warning'],
  STALE: ['停滞', 'info']
}
const sprintPct = computed(() => (m.value.sprintTotal ? Math.round((m.value.sprintArchived * 100) / m.value.sprintTotal) : 0))
const behind = computed(() => m.value.sprintTotal && sprintPct.value + 15 < m.value.timePct)
const weekName = (d) => '周' + '日一二三四五六'[dayjs(d).day()]
const isToday = (d) => dayjs(d).isSame(dayjs(), 'day')
const maxLoad = computed(() => Math.max(1, ...(o.value?.load || []).map((u) => u.todo + u.dev + u.testing)))
const riskLimit = ref(8)
</script>
<template>
  <Page title="项目总览" caption="迭代进度、风险和每个人手上的工作。点击任意任务查看详情。">
    <template #actions>
      <el-select v-model="sprintId" placeholder="选择迭代" aria-label="迭代" style="width: 200px" @change="changeSprint">
        <el-option v-for="s in o?.sprints || []" :key="s.id" :label="s.name + { ACTIVE: '（进行中）', PLANNED: '（未开始）', ENDED: '（已结束）' }[s.state]" :value="s.id" />
      </el-select>
    </template>
    <div v-if="o" v-loading="loading">
      <!-- ① 指标 -->
      <div class="metrics">
        <div class="metric" @click="go('board', { sprint: sprintId })">
          <div class="label">迭代进度</div>
          <div class="value">{{ m.sprintArchived }}<small>/{{ m.sprintTotal }} 已归档</small></div>
          <el-progress :percentage="sprintPct" :stroke-width="6" :show-text="false" :status="behind ? 'warning' : ''" />
          <div class="sub">时间已过 {{ m.timePct }}%<span v-if="behind" class="warn">，进度落后</span></div>
        </div>
        <div class="metric" :class="{ bad: m.overdue }" @click="go('tasks', { flag: 'overdue' })">
          <div class="label">延期任务</div>
          <div class="value">{{ m.overdue }}</div>
          <div class="sub">截止时间已过仍未确认完成</div>
        </div>
        <div class="metric" :class="{ warnc: m.dueSoon }" @click="go('tasks', { flag: 'dueSoon' })">
          <div class="label">即将到期</div>
          <div class="value">{{ m.dueSoon }}</div>
          <div class="sub">{{ o.metrics ? '按项目设置的提前天数' : '' }}</div>
        </div>
        <div class="metric" @click="go('tasks', { status: 'WAIT_TEST,TESTING' })">
          <div class="label">测试</div>
          <div class="value">{{ m.waitTest }}<small> 待测</small> · {{ m.testing }}<small> 测试中</small></div>
          <div class="sub" :class="{ warn: m.testWaitLong }">{{ m.testWaitLong ? m.testWaitLong + ' 项等待超过 2 天' : '没有积压' }}</div>
        </div>
        <div class="metric" :class="{ okc: m.waitArchive }" @click="go('tasks', { status: 'WAIT_ARCHIVE' })">
          <div class="label">待归档</div>
          <div class="value">{{ m.waitArchive }}</div>
          <div class="sub">测试已通过，等待项目经理归档</div>
        </div>
        <div class="metric" :class="{ bad: m.design_overdue }" @click="go('requirements')">
          <div class="label">需求设计</div>
          <div class="value">{{ m.designing }}<small> 待设计</small> · {{ m.reviewing }}<small> 待评审</small></div>
          <div class="sub" :class="{ warn: m.design_overdue }">{{ m.design_overdue ? m.design_overdue + ' 项设计逾期' : '没有逾期' }}</div>
        </div>
      </div>

      <router-link v-if="resources" class="delivery-card" style="display:flex;flex-wrap:wrap;gap:16px;align-items:center;margin-bottom:16px" :to="'/projects/'+p+'/resources'">
        <b>项目资源 · 生产</b><span>{{resources.total?'必需资源已到位 '+resources.done+' / '+resources.total:'尚未公示必需资源'}}</span>

        <span style="margin-left:auto">查看资源 →</span>
      </router-link>
      <!-- ② 甘特图 -->
      <section class="delivery-card">
        <div class="sec-head">
          <h3>进度甘特图</h3>
          <div class="tools">
            <el-select v-if="tl.teams.length" v-model="teamId" clearable placeholder="全部小组" aria-label="小组" style="width: 140px" @change="load">
              <el-option v-for="t in tl.teams" :key="t.id" :label="t.name" :value="t.id" />
            </el-select>
            <el-radio-group v-model="scale" size="small">
              <el-radio-button value="day">日</el-radio-button>
              <el-radio-button value="week">周</el-radio-button>
              <el-radio-button value="month">月</el-radio-button>
            </el-radio-group>
            <el-button v-if="canManageEvents" size="small" icon="Plus" @click="openEventCreate">添加事件</el-button>
          </div>
        </div>
        <div class="legend">
          <span v-for="k in ['TODO', 'DEV', 'WAIT_TEST', 'TESTING', 'WAIT_ARCHIVE', 'ARCHIVED']" :key="k"><i :style="{ background: STATUS[k].color }" />{{ STATUS[k].name }}</span>
          <span><i class="lg-late" />延期</span>
          <span><i class="lg-base" />原定截止</span>
          <span><i class="lg-node" />计划节点</span>
          <span><i class="lg-point" />进展</span>
          <span class="lg-fail">× 测试不通过</span>
        </div>
        <el-alert v-if="tl.truncated" type="warning" :closable="false" title="任务较多，只显示前 300 项，请按小组筛选" style="margin-bottom: 8px" />
        <Gantt v-if="tl.tasks.length || tl.events?.length" :tasks="tl.tasks" :requirements="tl.requirements" :events="tl.events || []" :scale="scale" @open="openTask" @open-event="openEventEdit" />
        <el-empty v-else description="本迭代还没有任务" :image-size="80" />
      </section>

      <section v-if="allEvents.length" class="delivery-card project-events">
        <div class="sec-head"><h3>项目事件 · {{allEvents.length}}</h3>
          <span class="muted">全部迭代及项目级事件，按实际或计划日期倒序</span>
        </div>
        <div class="event-stream">
          <article v-for="ev in allEvents" :key="ev.id" class="event-row">
            <div><time>{{ev.date}}</time><small>{{kinds[ev.kind]}} · {{ev.state}}</small></div>
            <div class="event-content">
              <b>{{ev.name}}</b> <small>{{ev.related||'项目级事件'}} {{ev.hidden?' · 大事记已撤下':''}}</small>
              <p v-if="ev.summary">{{ev.summary}}</p>
              <details v-if="ev.notes"><summary>事件说明</summary>{{ev.notes}}</details>
              <div v-if="ev.photos.length" class="event-photos">
               <el-image v-for="(id,j) in ev.photos" :key="id" fit="cover" :src="'/api'+root+'/photos/'+id" :alt="ev.name+' · '+(j+1)" :preview-src-list="ev.photos.map(f=>'/api'+root+'/photos/'+f)" :initial-index="j" preview-teleported loading="lazy"/>
              </div>
              <MilestoneFiles :root="root" :files="ev.files"/>
              <a v-if="ev.demo_url" :href="ev.demo_url" target="_blank" rel="noopener noreferrer">查看演示 ↗</a>
            </div>
            <el-button v-if="canManageEvents" link type="primary" @click="openEventEdit(ev)">编辑</el-button>
          </article>
        </div>
      </section>

      <!-- ③ 风险与日程 -->
      <div class="two">
        <section class="delivery-card">
          <div class="sec-head"><h3>风险与待办</h3><span class="muted">{{ o.risks.length }} 项</span></div>
          <el-empty v-if="!o.risks.length" description="没有风险，进展顺利" :image-size="70" />
          <ul class="risks">
            <li v-for="(r, i) in o.risks.slice(0, riskLimit)" :key="i" @click="openRisk(r)">
              <el-tag size="small" :type="RISK[r.kind]?.[1]" effect="dark">{{ RISK[r.kind]?.[0] }}</el-tag>
              <div class="rt">
                <div class="rn">{{ codeLabel(r.code, 'REQUIREMENT') }} {{ r.name }}</div>
                <div class="muted">{{ r.text }}{{ r.owner_name ? ' · 负责人 ' + r.owner_name : '' }}</div>
              </div>
            </li>
          </ul>
          <el-button v-if="o.risks.length > riskLimit" link type="primary" @click="riskLimit += 20">显示更多</el-button>
        </section>
        <section class="delivery-card">
          <div class="sec-head"><h3>本周日程</h3><span class="muted">截止的任务与计划节点</span></div>
          <div class="week">
            <div v-for="d in o.week" :key="d.date" class="wd" :class="{ today: isToday(d.date) }">
              <div class="wh">{{ weekName(d.date) }}<small>{{ dayjs(d.date).format('M/D') }}</small></div>
              <div v-for="(it, k) in d.items" :key="k" class="wi" :class="it.kind" @click="openTask(it)" :title="it.name">
                <template v-if="it.kind === 'TASK'"><i class="sd" :style="{ background: STATUS[it.status]?.color }" />{{ it.name }}<span class="muted"> {{ it.owner_name }}</span></template>
                <template v-else><i class="nd" :class="{ done: it.done }" />{{ it.name }}</template>
              </div>
              <div v-if="!d.items.length" class="muted none">—</div>
            </div>
          </div>
        </section>
      </div>

      <!-- ④ 负载与需求进度 -->
      <div class="two">
        <section class="delivery-card">
          <div class="sec-head"><h3>人员负载</h3><span class="muted">负责的未完成任务与待测任务</span></div>
          <div v-for="u in o.load" :key="u.user_id" class="load">
            <span class="ln">{{ u.nickname }}</span>
            <div class="lb">
              <i :style="{ width: (u.todo / maxLoad) * 100 + '%', background: STATUS.TODO.color }" :title="'未开始 ' + u.todo" />
              <i :style="{ width: (u.dev / maxLoad) * 100 + '%', background: STATUS.DEV.color }" :title="'执行中 ' + u.dev" />
              <i :style="{ width: (u.testing / maxLoad) * 100 + '%', background: STATUS.TESTING.color }" :title="'待测/测试中 ' + u.testing" />
            </div>
            <span class="lc">{{ u.todo + u.dev }}<small v-if="u.testing"> +测{{ u.testing }}</small></span>
            <el-tag v-if="u.overdue" size="small" type="danger" effect="plain">延期 {{ u.overdue }}</el-tag>
          </div>
          <div class="legend small">
            <span><i :style="{ background: STATUS.TODO.color }" />未开始</span><span><i :style="{ background: STATUS.DEV.color }" />执行中</span><span><i :style="{ background: STATUS.TESTING.color }" />测试</span>
          </div>
        </section>
        <section class="delivery-card">
          <div class="sec-head"><h3>需求进度</h3><el-button link type="primary" @click="go('requirements')">全部需求</el-button></div>
          <el-empty v-if="!o.requirements.length" description="还没有需求" :image-size="70" />
          <div v-for="r in o.requirements" :key="r.id" class="req" @click="go('requirements/' + r.id)">
            <div class="rq-top">
              <span class="rn">{{ codeLabel(r.code, 'REQUIREMENT') }} {{ r.name }}</span>
              <el-tag size="small" :type="REQ_STATUS[r.status]?.tag">{{ REQ_STATUS[r.status]?.name }}</el-tag>
            </div>
            <el-progress v-if="r.total" :percentage="Math.round((r.done * 100) / r.total)" :stroke-width="6" :format="() => r.done + '/' + r.total" :status="r.overdue ? 'exception' : r.status === 'DONE' ? 'success' : ''" />
            <div v-else class="muted">{{ r.design_overdue ? '设计已逾期' : r.status === 'DESIGNED' ? '设计已归档，等待拆解任务' : '尚未拆解任务' }} · {{ r.owner_name }}</div>
          </div>
        </section>
      </div>
    </div>
    <div v-else v-loading="true" style="height: 300px" />

    <MilestoneEditor v-if="selected&&canManageEvents" :node="selected" :root="root" :today="board.today"
      :sprints="tl.sprints||[]" :manager="canManageEvents" @saved="eventSaved" @manage="deleteSelected" @close="selected=null" />
  </Page>
</template>
<style scoped>
.event-stream{max-height:340px;overflow:auto}
.event-row{display:grid;grid-template-columns:115px minmax(0,1fr) auto;align-items:start;gap:10px;padding:14px 8px;border-top:1px solid var(--el-border-color-lighter);line-height:1.65}
.event-row time{display:block;font-weight:600;font-variant-numeric:tabular-nums}
.event-row small{color:var(--el-text-color-secondary)}
.event-content{overflow-wrap:anywhere}
.event-content p,.event-content details{color:var(--el-text-color-regular);white-space:pre-wrap}
.event-content summary{cursor:pointer}
.event-content .file-list{max-width:440px;margin-left:0}
.event-content a{color:var(--el-color-primary)}
.event-photos{display:flex;gap:6px;margin-top:6px;flex-wrap:wrap}
.event-photos .el-image{width:80px;height:54px;border-radius:6px}
@media(max-width:680px){.event-row{grid-template-columns:1fr auto}.event-content{grid-row:2;grid-column:1/-1}}

.metrics { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 12px; margin-bottom: 16px; }
.metric { border: 1px solid var(--el-border-color-lighter); border-radius: 9px; padding: 14px 16px; cursor: pointer; background: var(--el-bg-color); transition: box-shadow 0.15s; }
.metric:hover { box-shadow: 0 2px 12px #0001; }
.metric .label { color: var(--el-text-color-secondary); font-size: 13px; }
.metric .value { font-size: 26px; font-weight: 600; margin: 6px 0; white-space: nowrap; }
.metric .value small { font-size: 12px; font-weight: normal; color: var(--el-text-color-secondary); }
.metric .sub { font-size: 12px; color: var(--el-text-color-secondary); margin-top: 4px; }
.metric.bad .value { color: var(--el-color-danger); }
.metric.warnc .value { color: var(--el-color-warning); }
.metric.okc .value { color: var(--el-color-success); }
.warn { color: var(--el-color-warning); }
.sec-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; gap: 10px; flex-wrap: wrap; }
.sec-head h3 { margin: 0; font-size: 15px; }
.tools { display: flex; gap: 10px; align-items: center; }
.legend { display: flex; gap: 14px; flex-wrap: wrap; font-size: 12px; color: var(--el-text-color-secondary); margin-bottom: 10px; }
.legend.small { margin: 10px 0 0; }
.legend i { display: inline-block; width: 12px; height: 8px; border-radius: 2px; margin-right: 4px; vertical-align: middle; }
.legend .lg-late { background: repeating-linear-gradient(45deg, var(--el-color-danger), var(--el-color-danger) 3px, var(--el-color-danger-light-5) 3px, var(--el-color-danger-light-5) 6px); }
.legend .lg-base { height: 0; border-top: 2px dashed var(--el-text-color-secondary); border-radius: 0; }
.legend .lg-node { width: 7px; height: 7px; transform: rotate(45deg); border: 2px solid var(--el-color-primary); }
.legend .lg-point { width: 5px; height: 5px; border-radius: 50%; background: var(--el-color-primary); }
.lg-fail { color: var(--el-color-danger); }
.two { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.risks { list-style: none; padding: 0; margin: 0; }
.risks li { display: flex; gap: 10px; align-items: flex-start; padding: 8px 6px; border-radius: 6px; cursor: pointer; }
.risks li:hover { background: var(--el-fill-color-light); }
.rt { min-width: 0; flex: 1; }
.rn { font-size: 13px; font-weight: 500; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.week { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); gap: 6px; }
.wd { background: var(--el-fill-color-lighter); border-radius: 6px; padding: 6px; min-height: 120px; }
.wd.today { background: var(--el-color-primary-light-9); outline: 1px solid var(--el-color-primary-light-5); }
.wh { font-weight: 600; font-size: 13px; margin-bottom: 6px; }
.wh small { font-weight: normal; color: var(--el-text-color-secondary); margin-left: 4px; }
.wi { font-size: 12px; background: var(--el-bg-color); border-radius: 4px; padding: 3px 5px; margin-bottom: 4px; cursor: pointer; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.sd { display: inline-block; width: 6px; height: 6px; border-radius: 50%; margin-right: 4px; }
.nd { display: inline-block; width: 6px; height: 6px; transform: rotate(45deg); border: 1.5px solid var(--el-color-primary); margin-right: 5px; }
.nd.done { background: var(--el-color-success); border-color: var(--el-color-success); }
.none { text-align: center; }
.load { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; font-size: 13px; }
.ln { width: 72px; flex: none; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.lb { flex: 1; height: 10px; background: var(--el-fill-color-light); border-radius: 5px; overflow: hidden; display: flex; }
.lb i { height: 100%; }
.lc { width: 70px; flex: none; text-align: right; }
.lc small { color: #7347c9; }
.req { padding: 8px 6px; border-radius: 6px; cursor: pointer; }
.req:hover { background: var(--el-fill-color-light); }
.rq-top { display: flex; justify-content: space-between; gap: 8px; align-items: center; margin-bottom: 4px; }
@media (max-width: 1300px) { .metrics { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
@media (max-width: 900px) {
  .two { grid-template-columns: 1fr; }
  .week { grid-template-columns: 1fr; }
  .wd { min-height: 0; }
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
