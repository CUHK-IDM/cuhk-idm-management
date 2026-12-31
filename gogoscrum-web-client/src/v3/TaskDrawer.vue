<script setup>
// 任务详情抽屉（9.5）。由地址参数 ?task=ID 打开，任何页面都可以使用。
import { ref, reactive, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import dayjs from 'dayjs'
import { provideCommits } from './github'
import TaskTimeline from './TaskTimeline.vue'
import TaskCases from './TaskCases.vue'
import TaskTest from './TaskTest.vue'
import TaskForm from './TaskForm.vue'
import OutputEditor from './OutputEditor.vue'
import OutputLinks from './OutputLinks.vue'
import RelatedDiscussions from './RelatedDiscussions.vue'
import {selectedOutputs} from './outputs'
import Attach from './Attach.vue'
import PersonSelect from './PersonSelect.vue'
import DesignView from './DesignView.vue'
import {aiText} from './resources'
import {missgelProduction} from './projectPrompts'
import { api, useMe, STATUS, taskSteps, taskStep, isGeneral, taskStatus, taskKind, PRIORITY, flags, day, full, changed, useLive, codeLabel } from './core'
import RemoveIssue from './RemoveIssue.vue'
const route = useRoute()
const router = useRouter()
const id = computed(() => route.query.task)
const intent = computed(() => route.query.intent)
const t = ref(null)
const resourceIdentity=useMe(),promptFallback=ref('')
async function copyAI(){
 const task=t.value
 const pid=route.params.projectId || task.project_id
 const published=await api.get('/projects/'+pid+'/resources/prod')
 if (t.value?.id!==task.id || !resourceIdentity.value.menus.includes('resources')) return
 const description=[
   (task.description||'').replace(/<[^>]+>/g,' ').replace(/\s+/g,' ').trim(),
   task.criteria?.trim() && '通过条件　'+task.criteria.trim()
 ].filter(Boolean).join('\n')
 const text=aiText(published.data||{},codeLabel(task.code,'TASK'),task.name,description,missgelProduction(pid))
 try{await navigator.clipboard.writeText(text);ElMessage.success('已复制当前任务的 AI 提示词')}
 catch{promptFallback.value=text}
}
async function copyPrefix(){
  const prefix='['+codeLabel(t.value.code,'TASK')+'] '
  try { await navigator.clipboard.writeText(prefix); ElMessage.success('已复制 '+prefix) }
  catch { ElMessage.info('提交前缀 '+prefix) }
}
const commits = provideCommits(() => t.value?.outputs, id)
const tab = ref('timeline')
const loading = ref(false)
const narrow = window.matchMedia('(max-width: 900px)').matches
async function load() {
  if (!id.value) return
  loading.value = true
  try {
    t.value = await api.get('/tasks/' + id.value)
    if (t.value.direct_finish) {
      if (['test','rounds','cases'].includes(tab.value)) tab.value = 'timeline'
      if (['complete','tester','archive','reject'].includes(dlg.value)) dlg.value = ''
    }
  } catch {
    close()
  } finally {
    loading.value = false
  }
}
watch(
  id,
  async (v, old) => {
    if (!v) return (t.value = null)
    if (v !== old) {
      t.value = null
      await load()
      tab.value = t.value?.actions?.test !== undefined ? 'test' : 'timeline'
      if (intent.value) openIntent(intent.value)
    }
  },
  { immediate: true }
)
useLive(() => id.value && load())
function close() {
  const q = { ...route.query }
  delete q.task
  delete q.intent
  router.replace({ query: q })
}
async function refresh() {
  await load()
}
const visible = computed({ get: () => !!id.value, set: (v) => !v && close() })
const a = computed(() => t.value?.actions || {})
const has = (k) => a.value[k] !== undefined
const why = (k) => a.value[k] || ''
const status = computed(() => STATUS[t.value?.status] || {})

// ---------- 简单动作 ----------
async function run(path, body = {}, message) {
  try {
    t.value = await api.post('/tasks/' + t.value.id + path, { revision: t.value.revision, ...body })
    changed()
    if (message) ElMessage.success(message)
    return true
  } catch {
    await load()
    return false
  }
}
const start = () => run('/start', {}, '任务已开始')
const finishing = ref(false)
async function finish() {
  if (finishing.value) return
  finishing.value = true
  try { await run('/finish', {}, '任务已完成') }
  finally { finishing.value = false }
}
const startTest = async () => (await run('/test/start', {}, '已开始测试')) && (tab.value = 'test')
const designChecked = () => run('/design-checked', {}, '已标记为核对完成')
async function remind() {
  await api.post('/tasks/' + t.value.id + '/remind-cases')
  ElMessage.success('已提醒任务创建者 ' + t.value.creator_name + ' 补充用例')
}
function copyLink() {
  navigator.clipboard?.writeText(location.origin + route.path + '?task=' + t.value.id)
  ElMessage.success('链接已复制')
}

// ---------- 对话框 ----------
const dlg = ref('')
const busy = ref(false)
const form = reactive({ summary: '', outputIds: [], outputs: [], files: [], mode: 'auto', testerId: '', note: '', reason: '', helperId: '', untilAt: null })
const testerOptions = ref({ options: [], autoAvailable: false, auto: {} })
async function open(kind) {
  Object.assign(form, { summary: '', outputIds: [], outputs: [], files: [], mode: 'auto', testerId: '', note: '', reason: '', helperId: '', untilAt: null })
  if (kind === 'complete' || kind === 'tester') {
    testerOptions.value = await api.get('/tasks/' + t.value.id + '/tester-options')
    if (kind === 'complete') {
      form.mode = testerOptions.value.preset ? 'pick' : testerOptions.value.autoAvailable ? 'auto' : 'pick'
      form.testerId = testerOptions.value.preset || ''
    }
  }
  dlg.value = kind
}
/** 看板拖拽或其他页面的快捷入口：只打开对应操作，最终仍由服务端校验。 */
function openIntent(k) {
  if (k === 'cases' && !t.value.direct_finish) {
    tab.value = 'cases'
    return
  }
  const known = ['start', 'complete', 'startTest', 'test', 'archive', 'reject', 'reopen']
  if (!known.includes(k)) return
  if (!has(k)) return ElMessage.warning('当前状态下你不能执行该操作')
  if (why(k)) return ElMessage.warning(why(k))
  if (k === 'start') start()
  else if (k === 'startTest') startTest()
  else if (k === 'test') tab.value = 'test'
  else open(k)
}
async function submit() {
  if (dlg.value === 'complete' && form.mode === 'pick' && !form.testerId) {
    ElMessage.warning('请选择测试人')
    return
  }
  busy.value = true
  const k = dlg.value
  let ok = false
  if (k === 'complete')
    ok = await run('/complete', {
      summary: form.summary,
      outputIds: form.outputIds,
      outputs: selectedOutputs(form.outputs),
      fileIds: form.files.map((f) => f.id),
      auto: form.mode === 'auto',
      testerId: form.mode === 'pick' ? form.testerId || null : null
    }, '已确认完成，等待测试')
  else if (k === 'archive') ok = await run('/archive', { note: form.note }, '任务已归档')
  else if (k === 'reject') ok = await run('/reject', { reason: form.reason }, '已驳回，任务回到执行中')
  else if (k === 'reopen') ok = await run('/reopen', { reason: form.reason }, '任务已重新打开')
  else if (k === 'cancel') ok = await run('/cancel', { reason: form.reason }, '任务已取消')
  else if (k === 'tester') ok = await run('/tester', { testerId: form.testerId, reason: form.reason }, '已改派测试人')
  else if (k === 'block')
    ok = await api
      .post('/tasks/' + t.value.id + '/blockers', { reason: form.reason, helperId: form.helperId || null, untilAt: form.untilAt })
      .then((x) => ((t.value = x), changed(), true))
      .catch(() => false)
  busy.value = false
  if (ok) dlg.value = ''
}
const resolving = ref(null)
const resolution = ref('')
async function resolve() {
  try {
    t.value = await api.post('/tasks/' + t.value.id + '/blockers/' + resolving.value.id + '/resolve', { resolution: resolution.value })
    changed()
    resolving.value = null
    resolution.value = ''
  } catch {
    /* 已提示 */
  }
}
const TITLES = {
  complete: '确认完成并提交测试',
  archive: '归档工作任务',
  reject: '驳回任务',
  reopen: '重新打开任务',
  cancel: '取消任务',
  tester: '改派测试人',
  block: '登记阻塞'
}
const BUTTONS = { complete: '确认完成', archive: '归档', reject: '驳回', reopen: '重新打开', cancel: '取消任务', tester: '改派', block: '登记阻塞' }
const archiveFacts = computed(() => {
  const x = t.value
  if (!x) return []
  const planned = x.planned_start ? dayjs(x.planned_start).format('M月D日') + ' → ' + day(x.baseline_due || x.due_time) : '截止 ' + day(x.baseline_due || x.due_time)
  return [
    ['计划', planned],
    ['实际', day(x.created_time) + ' → ' + day(x.first_completed_at) + '（首次确认完成）'],
    ['是否延期', x.was_overdue ? '是，截止后才确认完成' : '否'],
    ['测试轮次', x.test_round + ' 轮，最后一轮' + (x.last_conclusion === 'PASS' ? '通过' : x.last_conclusion === 'FAIL' ? '不通过' : '—')],
    ['进展记录', x.progress_count + ' 条']
  ]
})
const editOpen = ref(false)
</script>
<template>
  <el-dialog :model-value="!!promptFallback" title="手动复制 AI 提示词" append-to-body width="min(600px,95vw)" @close="promptFallback=''"><el-input :model-value="promptFallback" readonly type="textarea" :rows="12" @focus="e=>e.target.select()"/></el-dialog>
  <el-drawer v-model="visible" :size="narrow ? '100%' : '960px'" class="v3-task-drawer" :with-header="false" append-to-body destroy-on-close>
    <el-skeleton v-if="!t" :rows="8" animated style="padding: 24px" />
    <div v-else class="wrap">
      <header>
        <div class="title">
          <span class="code">{{ codeLabel(t.code, 'TASK') }}</span>
          <el-button v-if="!isGeneral(t) && t.code" link type="primary" size="small" @click="copyPrefix">复制提交前缀</el-button>
          <el-button v-if="!isGeneral(t) && resourceIdentity.menus.includes('resources')" link type="primary" size="small" title="自动带入任务编号、说明和通过条件，复制给开发工具完成开发与本地验证" @click="copyAI">复制 AI 提示词</el-button>
          <h2>{{ t.name }}</h2>
        </div>
        <div class="tools">
          <el-button link icon="Link" @click="copyLink">复制链接</el-button>
          <el-button link icon="Close" aria-label="关闭" @click="close" />
        </div>
      </header>
      <div class="status-line">
        <el-steps :active="taskStep(t)" finish-status="success" simple class="steps" v-if="t.status !== 'CANCELLED'">
          <el-step v-for="[k, name] in taskSteps(t)" :key="k" :title="name" />
        </el-steps>
        <el-tag v-else type="info">已取消：{{ t.cancel_reason }}</el-tag>
      </div>
      <div class="badges">
        <el-tag :color="status.color" effect="dark" style="border: none">{{ taskStatus(t) }}</el-tag>
        <el-tag :type="isGeneral(t) ? 'success' : 'info'" effect="plain">{{ taskKind(t) }}</el-tag>
        <el-tag v-for="f in flags(t)" :key="f.text" :type="f.type" effect="plain">{{ f.text }}</el-tag>
        <span v-if="t.test_round" class="muted">第 {{ t.test_round }} 轮测试</span>
      </div>
      <div class="actions">
        <el-button v-if="has('finish')" type="primary" icon="Check" :loading="finishing" :disabled="!!why('finish')" :title="why('finish')" @click="finish">完成任务</el-button>
        <el-button v-if="has('start')" :type="isGeneral(t) ? 'default' : 'primary'" :disabled="!!why('start')" @click="start">开始任务</el-button>
        <template v-if="has('complete')">
          <el-tooltip :disabled="!why('complete')" :content="why('complete')" placement="top">
            <span><el-button type="primary" :disabled="!!why('complete')" @click="open('complete')">确认完成</el-button></span>
          </el-tooltip>
        </template>
        <el-button v-if="has('startTest')" type="primary" :disabled="!!why('startTest')" @click="startTest">开始测试</el-button>
        <el-button v-if="has('test')" type="primary" @click="tab = 'test'">录入测试结果</el-button>
        <el-button v-if="has('archive')" type="success" @click="open('archive')">归档</el-button>
        <el-button v-if="has('reject')" @click="open('reject')">驳回</el-button>
        <el-button v-if="has('reopen')" @click="open('reopen')">重新打开</el-button>
        <el-button v-if="has('changeTester')" @click="open('tester')">改派测试人</el-button>
        <el-button v-if="has('block')" @click="open('block')">标记阻塞</el-button>
        <el-button v-if="has('designChecked')" type="warning" plain @click="designChecked">已核对设计变更</el-button>
        <el-button v-if="has('edit')" icon="Edit" @click="editOpen = true">修改信息</el-button>
        <el-button v-if="has('cancel')" type="danger" plain @click="open('cancel')">取消任务</el-button>
        <RemoveIssue kind="tasks" :id="t.id" @removed="close"/>
      </div>
      <div v-if="has('complete') && why('complete') === '请先创建测试用例'" class="notice">
        任务还没有测试用例，请联系任务创建者 {{ t.creator_name }}。
        <el-button v-if="has('remindCases')" link type="primary" @click="remind">提醒创建者</el-button>
      </div>
      <div v-for="b in t.blockers" :key="b.id" class="blocker">
        <el-icon><WarningFilled /></el-icon>
        <span>阻塞：{{ b.reason }}<template v-if="b.helper_name">（协调人：{{ b.helper_name }}）</template><template v-if="b.until_at">，预计 {{ day(b.until_at) }} 解决</template></span>
        <el-button v-if="has('block')" link type="primary" @click="resolving = b">解除阻塞</el-button>
      </div>
      <div v-if="isGeneral(t) && t.description" class="brief pre">{{ t.description }}</div>
      <div class="body">
        <section class="main">
          <el-tabs v-model="tab">
            <el-tab-pane v-if="has('test')" label="执行测试" name="test"><TaskTest :task="t" mode="run" @refresh="refresh" /></el-tab-pane>
            <el-tab-pane label="任务时间轴" name="timeline"><TaskTimeline :task="t" @refresh="refresh" /></el-tab-pane>
            <el-tab-pane :label="'工作成果 (' + (t.outputs?.length||0) + ')'" name="outputs">
              <OutputLinks v-if="t.outputs?.length" :rows="t.outputs" details/>
              <el-empty v-else description="可在提交进展时添加成果链接" :image-size="55"/>
            </el-tab-pane>
            <el-tab-pane label="关联讨论" name="discussions">
              <RelatedDiscussions v-if="tab==='discussions'" kind="TASK" :target="t.id"/>
            </el-tab-pane>
            <el-tab-pane label="任务描述" name="desc">
              <div v-if="isGeneral(t)" class="pre">{{ t.description || '未填写任务描述' }}</div>
              <div v-else class="rich" v-html="t.description || '<p class=muted>未填写任务描述</p>'" />
              <h4>附件</h4>
              <Attach :model-value="t.files" readonly />
            </el-tab-pane>
            <el-tab-pane v-if="!t.direct_finish" :label="'测试用例 (' + t.case_count + ')'" name="cases"><TaskCases :task="t" @refresh="refresh" /></el-tab-pane>
            <el-tab-pane v-if="!t.direct_finish" label="测试记录" name="rounds"><TaskTest v-if="tab === 'rounds'" :task="t" mode="history" /></el-tab-pane>
            <el-tab-pane v-if="t.can_view_design" label="需求设计" name="design"><DesignView v-if="tab === 'design'" :task-id="t.id" /></el-tab-pane>
          </el-tabs>
        </section>
        <aside class="props">
          <dl>
            <template v-if="!isGeneral(t)">
            <dt>所属需求</dt>
            <dd>
              <template v-if="t.internal">内部安排</template>
              <router-link v-else-if="t.can_view_requirement" :to="'/projects/' + route.params.projectId + '/requirements/' + t.requirement_id">{{ t.requirement_code }} {{ t.requirement_name }}</router-link>
              <template v-else>{{ t.requirement_name }}</template>
            </dd>
            </template>
            <dt>所属迭代</dt>
            <dd>{{ t.sprint_name || '未指定' }}</dd>
            <dt>负责人</dt>
            <dd>{{ t.owner_name || '—' }}</dd>
            <dt>协助人</dt>
            <dd>{{ t.collaborator_names || '—' }}</dd>
            <dt v-if="!t.direct_finish">测试人</dt>
            <dd v-if="!t.direct_finish">{{ t.tester_name || '确认完成时再定' }}</dd>
            <dt>计划开始</dt>
            <dd>{{ t.planned_start ? day(t.planned_start) : '—' }}</dd>
            <dt>截止时间</dt>
            <dd>
              {{ full(t.due_time) }}
              <div v-if="t.delay_days > 0" class="muted">基线 {{ full(t.baseline_due) }}，累计延后 {{ t.delay_days }} 天</div>
            </dd>
            <dt>优先级</dt>
            <dd><span class="dot" :style="{ background: PRIORITY[t.priority]?.color }" />{{ PRIORITY[t.priority]?.name }}</dd>
            <dt>所属小组</dt>
            <dd>{{ t.team_name || '—' }}</dd>
            <dt>创建者</dt>
            <dd>{{ t.creator_name }} · {{ day(t.created_time) }}</dd>
            <template v-if="t.archived_at">
              <dt>{{ t.direct_finish ? '完成' : '归档' }}</dt>
              <dd>{{ t.archived_by_name }} · {{ day(t.archived_at) }}</dd>
            </template>
          </dl>
          <template v-if="!isGeneral(t)">
          <h4>通过条件</h4>
          <p class="pre">{{ t.criteria || '—' }}</p>
          </template>
          <template v-if="!isGeneral(t) || t.node_total">
          <h4>计划节点（{{ t.node_done }}/{{ t.node_total }}）</h4>
          <ul class="nodes">
            <li v-for="m in t.milestones" :key="m.id" :class="{ done: m.done_at, late: m.is_late }">
              <span class="diamond" />{{ m.name }}
              <span class="muted">{{ m.done_at ? '已完成 ' + day(m.done_at) : '计划 ' + day(m.planned_date) }}</span>
            </li>
            <li v-if="!t.milestones.length" class="muted">没有计划节点</li>
          </ul>
          </template>
        </aside>
      </div>
    </div>

    <el-dialog :model-value="!!dlg" :title="TITLES[dlg]" width="560px" append-to-body :close-on-click-modal="false" @update:model-value="(v) => v || (dlg = '')">
      <el-form label-position="top" @submit.prevent>
        <template v-if="dlg === 'complete'">
          <el-form-item label="完成说明" required>
            <el-input v-model="form.summary" type="textarea" :rows="4" maxlength="5000" placeholder="说明完成了哪些内容、如何自测、需要测试特别注意的地方" />
          </el-form-item>
          <el-form-item v-if="t.outputs?.length" label="选择已有成果（保留原完成人）">
            <el-checkbox-group v-model="form.outputIds" :max="10-selectedOutputs(form.outputs).length" class="choices">
              <el-checkbox v-for="o in t.outputs" :key="o.id" :value="o.id" :title="o.url">{{o.restricted ? '已登记 · 内容受限' : o.title || commits[o.id]?.commit?.message || o.url}} · {{o.author_name}}</el-checkbox>
            </el-checkbox-group>
          </el-form-item>
          <el-form-item label="补充成果（本轮合计最多 10 条）">
            <OutputEditor v-model="form.outputs" :max="10-form.outputIds.length"/>
          </el-form-item>
          <el-form-item label="附件"><Attach v-model="form.files" /></el-form-item>
          <el-form-item label="测试人" required>
            <el-radio-group v-model="form.mode">
              <el-radio value="auto" :disabled="!testerOptions.autoAvailable">系统自动分配</el-radio>
              <el-radio value="pick">指定测试人</el-radio>
            </el-radio-group>
            <div class="muted block">
              <template v-if="!testerOptions.autoAvailable">暂无独立测试人员，可指定本任务的开发人员自测。</template>
              <template v-else-if="form.mode === 'auto'">将分配给 {{ testerOptions.auto.nickname }}（当前待测 {{ testerOptions.auto.load_count }} 项）。从测试角色中选择待测任务最少的人，不会分给本任务的参与者。</template>
            </div>
            <el-select v-if="form.mode === 'pick'" v-model="form.testerId" filterable placeholder="选择测试人" style="width: 100%; margin-top: 6px">
              <el-option v-for="o in testerOptions.options" :key="o.user_id" :label="o.nickname + '（待测 ' + o.load_count + '）' + (o.participant ? ' · 自测' : '')" :value="o.user_id" />
            </el-select>
          </el-form-item>
        </template>
        <template v-else-if="dlg === 'archive'">
          <dl class="facts">
            <template v-for="[k, v] in archiveFacts" :key="k"><dt>{{ k }}</dt><dd>{{ v }}</dd></template>
          </dl>
          <el-form-item label="归档意见">
            <el-input v-model="form.note" type="textarea" :rows="3" maxlength="1000" placeholder="选填，例如：按期交付，导出性能满足要求" />
          </el-form-item>
          <p class="muted">如需返工，请关闭此对话框后点击「驳回」并填写原因。</p>
        </template>
        <template v-else-if="dlg === 'tester'">
          <el-form-item label="新测试人" required>
            <el-select v-model="form.testerId" filterable placeholder="选择测试人" style="width: 100%">
              <el-option v-for="o in testerOptions.options.filter((x) => x.user_id !== t.tester_id)" :key="o.user_id" :label="o.nickname + '（待测 ' + o.load_count + '）' + (o.participant ? ' · 自测' : '')" :value="o.user_id" />
            </el-select>
          </el-form-item>
          <el-form-item label="改派原因" required>
            <el-input v-model="form.reason" maxlength="500" placeholder="例如：原测试人请假" />
          </el-form-item>
        </template>
        <template v-else-if="dlg === 'block'">
          <el-form-item label="阻塞原因" required>
            <el-input v-model="form.reason" type="textarea" :rows="3" maxlength="1000" placeholder="说明卡在哪里、需要谁做什么" />
          </el-form-item>
          <el-form-item label="协调人">
            <PersonSelect v-model="form.helperId" clearable placeholder="选填，需要谁协助解除" />
          </el-form-item>
          <el-form-item label="预计解决时间">
            <el-date-picker v-model="form.untilAt" type="datetime" format="YYYY-MM-DD HH:mm" placeholder="选填" style="width: 100%" />
          </el-form-item>
          <p class="muted">有未解除的阻塞时不能确认完成。</p>
        </template>
        <template v-else>
          <el-form-item :label="{ reject: '驳回原因', reopen: '重新打开原因', cancel: '取消原因' }[dlg]" required>
            <el-input
              v-model="form.reason"
              type="textarea"
              :rows="3"
              maxlength="1000"
              :placeholder="{ reject: '说明需要返工的内容，任务将回到执行中，下次确认完成开启新一轮测试', reopen: '说明返工原因，任务将回到执行中', cancel: '说明取消原因，取消后不计入需求进度' }[dlg]" />
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="dlg = ''">取消</el-button>
        <el-button v-if="dlg === 'archive'" @click="dlg = 'reject'">驳回</el-button>
        <el-button :type="dlg === 'cancel' ? 'danger' : 'primary'" :loading="busy" @click="submit">{{ BUTTONS[dlg] }}</el-button>
      </template>
    </el-dialog>

    <el-dialog :model-value="!!resolving" title="解除阻塞" width="480px" append-to-body @close="resolving = null">
      <p class="muted">阻塞：{{ resolving?.reason }}</p>
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="解除说明" required>
          <el-input v-model="resolution" type="textarea" :rows="3" maxlength="1000" placeholder="说明问题如何解决" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resolving = null">取消</el-button>
        <el-button type="primary" @click="resolve">解除阻塞</el-button>
      </template>
    </el-dialog>
    <TaskForm v-if="t" v-model="editOpen" :task="t" @saved="(x) => (t = x)" />
  </el-drawer>
</template>
<style scoped>
.brief {padding:12px 15px;border-radius:9px;background:var(--el-fill-color-light);color:var(--el-text-color-regular);max-height:120px;overflow:auto;line-height:1.7;margin:10px 0;overflow-wrap:anywhere;white-space:pre-line}

.wrap { padding: 18px 24px 30px; }
header { display: flex; justify-content: space-between; gap: 12px; align-items: flex-start; }
.title { display: flex; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.title h2 { margin: 0; font-size: 20px; font-weight: 600; }
.code { color: var(--el-text-color-secondary); font-family: monospace; }
.status-line { margin: 14px 0 10px; }
.steps { padding: 8px 14px; }
.badges { display: flex; gap: 6px; align-items: center; flex-wrap: wrap; margin-bottom: 12px; }
.actions { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 10px; }
.notice { background: var(--el-color-warning-light-9); color: var(--el-color-warning-dark-2); padding: 8px 12px; border-radius: 6px; font-size: 13px; margin-bottom: 10px; }
.blocker { display: flex; gap: 6px; align-items: center; background: var(--el-color-danger-light-9); color: var(--el-color-danger); padding: 8px 12px; border-radius: 6px; font-size: 13px; margin-bottom: 8px; }
.body { display: grid; grid-template-columns: minmax(0, 1fr) 260px; gap: 22px; }
.main { min-width: 0; }
.props { border-left: 1px solid var(--el-border-color-lighter); padding-left: 18px; font-size: 13px; }
.props dl { display: grid; grid-template-columns: 70px 1fr; gap: 8px 8px; margin: 8px 0 16px; }
.props dt { color: var(--el-text-color-secondary); }
.props dd { margin: 0; word-break: break-all; }
.props h4, .main h4 { font-size: 13px; margin: 14px 0 6px; }
.pre { white-space: pre-wrap; font-size: 13px; line-height: 1.7; margin: 0; }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 6px; }
.nodes { list-style: none; padding: 0; margin: 0; }
.nodes li { display: flex; align-items: center; gap: 6px; line-height: 26px; flex-wrap: wrap; }
.diamond { width: 9px; height: 9px; transform: rotate(45deg); border: 2px solid var(--el-color-primary); box-sizing: border-box; flex: none; }
.nodes li.done .diamond { background: var(--el-color-success); border-color: var(--el-color-success); }
.nodes li.late .diamond { border-color: var(--el-color-danger); }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.block { display: block; width: 100%; line-height: 1.6; margin-top: 4px; }
.rich { line-height: 1.8; font-size: 14px; overflow-x: auto; }
.choices{display:grid;width:100%;max-height:190px;overflow:auto}
.choices :deep(.el-checkbox__label){white-space:normal;overflow-wrap:anywhere}
.choices :deep(.el-checkbox){height:auto;margin:5px 0}
.facts { display: grid; grid-template-columns: 80px 1fr; gap: 6px; font-size: 13px; background: var(--el-fill-color-lighter); padding: 10px 14px; border-radius: 6px; }
.facts dt { color: var(--el-text-color-secondary); }
.facts dd { margin: 0; }
@media (max-width: 900px) {
  .body { grid-template-columns: minmax(0, 1fr); }
  .props { border-left: none; padding-left: 0; border-top: 1px solid var(--el-border-color-lighter); }
}
@media (max-width: 540px) {
  .wrap { padding: 0; }
  header { flex-wrap: wrap; gap: 6px; }
  .title { min-width: 0; gap: 6px; }
  .title h2 { flex-basis: 100%; overflow-wrap: anywhere; font-size: 18px; }
  header > :last-child { margin-left: auto; }
  .steps { padding: 8px; overflow-x: auto; }
  .steps :deep(.el-step__title) { font-size: 12px; white-space: nowrap; max-width: none; }
  .steps :deep(.el-step__arrow) { min-width: 14px; }
  .steps :deep(.el-step__head) { display: none; }
}
</style>
