<script setup>
// 新建 / 修改工作任务（6.3）。新建时可同时添加计划节点、测试用例和附件。
import { ref, reactive, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import dayjs from 'dayjs'
import Tinymce from '@/components/common/Tinymce.vue'
import SprintPicker from './SprintPicker.vue'
import PersonSelect from './PersonSelect.vue'
import CaseEdit from './CaseEdit.vue'
import Attach from './Attach.vue'
import { api, loadOptions, loadPeople, iso, ymd, changed, REQ_STATUS } from './core'
const props = defineProps({
  modelValue: Boolean,
  task: Object,
  requirementId: String,
  sprintId: String,
  initialMode: String,
  initialOwner: String
})
const emit = defineEmits(['update:modelValue', 'saved'])
const route = useRoute()
const p = route.params.projectId
const editing = computed(() => !!props.task)
const mode = ref('GENERAL')
import { useMe } from './core'
const identity = useMe()
const testing = computed(() => identity.value.menus.includes('cases'))
const general = computed(() => mode.value === 'GENERAL')
const ready = ref(false)
const opts = ref({ sprints: [], teams: [], requirements: [] })
const allSprints = ref(false)
const people = ref([])
const saving = ref(false)
const teamTouched = ref(false)
const blank = () => ({
  officeDescription: '',
  name: '',
  requirementId: '',
  sprintId: '',
  ownerId: null,
  collaboratorIds: [],
  teamId: '',
  testerId: '',
  plannedStart: null,
  dueTime: null,
  priority: 'NORMAL',
  description: '',
  criteria: '',
  milestones: [],
  cases: [],
  files: [],
  reason: ''
})
const f = reactive(blank())
const lockedReq = computed(() => editing.value && props.task.status !== 'TODO')
const inScope = computed(() => opts.value.requirements.filter(r =>
  !f.sprintId || allSprints.value || r.sprint_id === f.sprintId
))
const crossSprint = computed(() => f.sprintId && opts.value.requirements.find(r =>
  r.id === f.requirementId && r.sprint_id !== f.sprintId
))
const choices = computed(() => crossSprint.value && !allSprints.value
  ? [crossSprint.value, ...inScope.value] : inScope.value)
const originName = (r) => opts.value.sprints.find(s=>s.id===r.sprint_id)?.name || '其他迭代'
const original = ref({})
const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) return
    ready.value = false
    Object.assign(f, blank())
    teamTouched.value = false
    allSprints.value = false
    ;[opts.value, people.value] = await Promise.all([loadOptions(p), loadPeople(p)])
    mode.value = editing.value ? props.task.task_mode || 'DEVELOPMENT'
      : props.requirementId || !opts.value.canGeneral ? 'DEVELOPMENT' : props.initialMode || 'GENERAL'
    ready.value = true
    if (props.task) {
      const t = props.task
      Object.assign(f, {
        name: t.name,
        requirementId: t.requirement_id || '',
        sprintId: t.sprint_id,
        ownerId: t.owner_id,
        collaboratorIds: [...(t.collaborator_ids || [])],
        teamId: t.team_id || '',
        testerId: t.tester_id || '',
        plannedStart: t.planned_start,
        dueTime: t.due_time,
        priority: t.priority === 'TRIVIAL' ? 'LOW' : t.priority,
        officeDescription: t.description || '',
        description: t.description || '',
        criteria: t.criteria || '',
        milestones: (t.milestones || []).map((m) => ({ id: m.id, name: m.name, plannedDate: ymd(m.planned_date), done: !!m.done_at }))
      })
      teamTouched.value = true
      original.value = { due: t.due_time, owner: t.owner_id }
    } else {
      f.requirementId = props.requirementId || ''
      const req = opts.value.requirements.find((r) => r.id === f.requirementId)
      f.sprintId = props.sprintId || req?.sprint_id || opts.value.currentSprintId || ''
      if (props.initialOwner && (general.value || people.value.some(x => x.user_id === props.initialOwner && x.roles.some(role => ['DEV','TEST','LEAD','PM'].includes(role))))) f.ownerId = props.initialOwner
      if (!general.value) defaultDue()
    }
  }
)
function switchMode(next) {
  if (mode.value === next) return
  mode.value = next
  if (!general.value) {
    const person = people.value.find(x => x.user_id === f.ownerId)
    if (person && !person.roles.some(role => ['DEV','TEST','LEAD','PM'].includes(role))) f.ownerId = null
    if (!f.dueTime) defaultDue()
  } else if (f.dueTime && !f.plannedStart && dayjs(f.dueTime).isSame(dayjs(opts.value.sprints.find(x => x.id === f.sprintId)?.end_date).hour(18).minute(0), 'minute')) {
    f.dueTime = null
  }
}
function defaultDue() {
  const s = opts.value.sprints.find((x) => x.id === f.sprintId)
  if (s?.end_date) f.dueTime = dayjs(s.end_date).hour(18).minute(0).second(0).toDate()
}
function changeSprint(id) {
  if (f.sprintId === id) return
  const old = opts.value.sprints.find(s => s.id === f.sprintId)
  const automatic = !f.dueTime || (old?.end_date && dayjs(f.dueTime).isSame(dayjs(old.end_date).hour(18).minute(0), 'minute'))
  f.sprintId = id
  allSprints.value = false
  if (!editing.value && automatic) {
    f.dueTime = null
    defaultDue()
  }
}
watch(
  () => f.ownerId,
  (u) => {
    if (teamTouched.value || !u) return
    const person = people.value.find((x) => x.user_id === String(u))
    f.teamId = person?.main_team_id || f.teamId
    f.collaboratorIds = f.collaboratorIds.filter((x) => x !== u)
  }
)
const needReason = computed(
  () =>
    editing.value &&
    ((original.value.due && f.dueTime && Math.abs(dayjs(original.value.due).diff(dayjs(f.dueTime))) > 999) ||
      String(original.value.owner || '') !== String(f.ownerId || ''))
)
const testerLocked = computed(() => editing.value && !['TODO', 'DEV'].includes(props.task.status))
const addNode = () => f.milestones.push({ name: '', plannedDate: null })
const addCase = () => f.cases.push({ name: '', precondition: '', steps: [''], expected: '', importance: 'NORMAL' })

function payload() {
  const base = {
    taskMode: mode.value,
    name: f.name,
    requirementId: general.value ? null : f.requirementId || null,
    sprintId: f.sprintId || null,
    ownerId: f.ownerId || null,
    collaboratorIds: f.collaboratorIds,
    teamId: f.teamId || null,
    testerId: !testing.value || general.value ? null : f.testerId || null,
    plannedStart: iso(f.plannedStart),
    dueTime: iso(f.dueTime),
    priority: f.priority,
    description: general.value ? f.officeDescription : f.description,
    criteria: general.value ? null : f.criteria,
    milestones: f.milestones.map((m) => ({ id: m.id, name: m.name, plannedDate: ymd(m.plannedDate) }))
  }
  if (editing.value) return { ...base, revision: props.task.revision, reason: f.reason }
  return {
    ...base,
    cases: !testing.value || general.value ? [] : f.cases.map((c) => ({ ...c, steps: c.steps.filter((s) => s && s.trim()) })),
    fileIds: f.files.map((x) => x.id)
  }
}
async function save(more) {
  saving.value = true
  try {
    const t = editing.value
      ? await api.put('/tasks/' + props.task.id, payload())
      : await api.post('/projects/' + p + '/tasks', payload())
    changed()
    emit('saved', t)
    if (more) {
      const keep = { requirementId: f.requirementId, sprintId: f.sprintId, teamId: f.teamId, dueTime: f.dueTime, priority: f.priority }
      Object.assign(f, blank(), keep)
    } else visible.value = false
  } catch {
    /* 错误已提示，保留表单内容 */
  } finally {
    saving.value = false
  }
}
const reqLabel = (r) => r.code + ' ' + r.name + '（' + REQ_STATUS[r.status].name + '）'
</script>
<template>
  <el-dialog v-model="visible" :title="editing ? '修改工作任务' : '新建工作任务'" width="760px" top="5vh" :close-on-click-modal="false" class="v3-form-dialog task-editor" append-to-body>
    <el-form v-if="ready" label-position="top" :model="f" @submit.prevent>
      <div v-if="!editing && !requirementId && opts.canGeneral" class="mode-pick">
        <button type="button" :aria-pressed="general" @click="switchMode('GENERAL')">
          <b><el-icon><CircleCheck /></el-icon>事务任务</b><small>临时安排、日常协作，完成后直接结束</small>
        </button>
        <button type="button" :aria-pressed="!general" @click="switchMode('DEVELOPMENT')">
          <b><el-icon><Tickets /></el-icon>开发任务</b><small>{{ testing ? '关联需求，执行后提交测试、验收归档' : '关联需求和迭代，交付后直接完成' }}</small>
        </button>
      </div>
      <h4 v-else>{{ general ? '事务任务' : '开发任务' }}</h4>
      <el-form-item label="任务名称" required>
        <el-input v-model="f.name" maxlength="500" show-word-limit :placeholder="general ? '例如：整理周五项目例会材料' : '用动词开头，例如：实现订单导出接口'" />
      </el-form-item>
      <el-form-item v-if="general" label="任务描述">
        <el-input type="textarea" v-model="f.officeDescription" :rows="3" maxlength="10000" placeholder="需要做什么、交付给谁，有哪些注意事项（选填）" />
      </el-form-item>
      <div v-else class="two">
        <el-form-item label="所属迭代" required>
          <SprintPicker :model-value="f.sprintId" :sprints="opts.sprints"
            :disabled="editing && !['TODO','DEV'].includes(task.status)" @update:model-value="changeSprint" />
        </el-form-item>
        <el-form-item label="所属需求" required>
          <el-select v-model="f.requirementId" aria-label="所属需求" filterable :disabled="lockedReq" placeholder="按编号或名称搜索需求">
            <el-option v-if="editing && !task.requirement_id" label="内部开发（历史任务）" value="" />
            <el-option v-for="r in choices" :key="r.id" :label="reqLabel(r) + (r.sprint_id !== f.sprintId ? ' · ' + originName(r) : '')" :value="r.id" />
          </el-select>
          <div v-if="lockedReq" class="hint">已开始的任务不能更换需求</div>
          <div v-else-if="f.sprintId && opts.requirements.length" class="hint scope">
            <span>{{ allSprints ? '全部迭代' : '本迭代' }}可选 {{ inScope.length }} 条已归档设计</span>
            <el-button type="primary" link @click="allSprints = !allSprints">{{ allSprints ? '只看本迭代' : '查看全部迭代' }}</el-button>
          </div>
          <div v-else class="hint">只显示已归档设计的需求。请先归档设计或选择其他迭代。</div>
          <div v-if="crossSprint" class="hint cross">已保留跨迭代关联，需求属于「{{ originName(crossSprint) }}」。</div>
        </el-form-item>
      </div>
      <h4 v-if="!general">人员</h4>
      <div class="two">
        <el-form-item label="负责人" required>
          <PersonSelect v-model="f.ownerId" :roles="general ? [] : ['DEV', 'TEST', 'LEAD', 'PM']" placeholder="对任务结果负责的人" />
        </el-form-item>
        <el-form-item label="协助人">
          <PersonSelect v-model="f.collaboratorIds" multiple :exclude="f.ownerId ? [f.ownerId] : []" placeholder="一起完成任务的人，可提交进展和确认完成" />
        </el-form-item>
        <el-form-item v-if="!general || opts.teams.length" label="所属小组">
          <el-select v-model="f.teamId" placeholder="默认取负责人的主小组" @change="teamTouched = true">
            <el-option v-for="t in opts.teams" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="general" label="所属迭代">
          <el-select v-model="f.sprintId" clearable filterable aria-label="所属迭代" placeholder="不指定迭代">
            <el-option v-for="s in opts.sprints" :key="s.id" :value="s.id" :label="s.name + (s.state === 'ACTIVE' ? ' · 当前' : '')" />
          </el-select>
        </el-form-item>
        <el-form-item v-else-if="testing" label="测试人">
          <PersonSelect
            v-model="f.testerId"
            :roles="['TEST']"
            :self-testers="[f.ownerId, ...f.collaboratorIds].filter(Boolean)"
            :extra="[{ label: '确认完成时再定（可自动分配）', value: '' }]"
            :placeholder="testerLocked ? '测试阶段请在任务详情中改派' : '确认完成时再定'"
            :class="{ locked: testerLocked }" />
          <div class="hint">{{ testerLocked ? '任务已在测试阶段，请使用「改派测试人」' : '可指定参与开发的成员自测，自动分配只选其他测试人员' }}</div>
        </el-form-item>
      </div>
      <h4 v-if="!general">时间</h4>
      <div class="two">
        <el-form-item label="计划开始">
          <el-date-picker v-model="f.plannedStart" type="date" placeholder="不填则按创建当天显示在时间轴上" style="width: 100%" />
        </el-form-item>
        <el-form-item label="截止时间" :required="!general">
          <el-date-picker v-model="f.dueTime" type="datetime" format="YYYY-MM-DD HH:mm" :placeholder="general ? '可选，留空不限期' : '超过该时间仍未确认完成显示为延期'" style="width: 100%" />
        </el-form-item>
        <el-form-item label="优先级" required class="wide">
          <el-radio-group v-model="f.priority">
            <el-radio-button value="CRITICAL">紧急</el-radio-button>
            <el-radio-button value="MAJOR">高</el-radio-button>
            <el-radio-button value="NORMAL">普通</el-radio-button>
            <el-radio-button value="LOW">低</el-radio-button>
          </el-radio-group>
        </el-form-item>
      </div>
      <el-form-item v-if="!general && needReason" label="修改原因" required>
        <el-input v-model="f.reason" maxlength="500" placeholder="截止时间或负责人变更须说明原因，将记录在任务时间轴中" />
        <div class="hint">首次截止时间作为基线保留，总览时间轴会同时显示基线和当前截止时间</div>
      </el-form-item>
      <template v-if="!general">
      <h4>内容</h4>
      <el-form-item label="任务描述" :required="!editing">
        <Tinymce v-model="f.description" :height="220" menubar="" toolbar="bold italic forecolor | bullist numlist | link image table | code" />
        <div class="hint">写清做什么、怎么做、涉及哪些模块或文件</div>
      </el-form-item>
      <el-form-item label="通过条件" required>
        <el-input v-model="f.criteria" type="textarea" :rows="3" maxlength="5000" placeholder="列出可以检查的结果，每行一条。例如：导出文件只包含当前筛选结果" />
      </el-form-item>
      </template>
      <el-form-item label="计划节点">
        <div class="nodes">
          <div v-for="(m, i) in f.milestones" :key="i" class="node">
            <el-input v-model="m.name" :disabled="m.done" maxlength="100" placeholder="节点名称，例如：接口联调完成" :aria-label="'第 ' + (i + 1) + ' 个节点名称'" />
            <el-date-picker v-model="m.plannedDate" :disabled="m.done" type="date" placeholder="计划日期" :aria-label="'第 ' + (i + 1) + ' 个节点日期'" />
            <el-tag v-if="m.done" type="success" size="small">已完成</el-tag>
            <el-button v-else link type="danger" :aria-label="'删除节点 ' + (m.name || i + 1)" @click="f.milestones.splice(i, 1)">删除</el-button>
          </div>
          <el-button link type="primary" icon="Plus" @click="addNode">添加计划节点</el-button>
          <div v-if="!general || f.milestones.length" class="hint">选填。提交进展时可标记完成对应节点，时间线上显示为菱形。节点日期须在任务排期内。</div>
        </div>
      </el-form-item>
      <el-form-item v-if="!editing" label="附件">
        <Attach v-model="f.files" />
      </el-form-item>
      <template v-if="testing && !editing && !general">
        <h4>测试用例</h4>
        <p class="hint block">现在添加，或创建任务后在「测试用例」页签补充。没有用例时，执行成员无法确认完成。</p>
        <div v-for="(c, i) in f.cases" :key="i" class="case-card">
          <div class="case-head">
            <b>用例 {{ i + 1 }}</b>
            <el-button link type="danger" @click="f.cases.splice(i, 1)">删除此用例</el-button>
          </div>
          <CaseEdit :model-value="c" :index="i" />
        </div>
        <el-button icon="Plus" @click="addCase">添加测试用例</el-button>
      </template>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button v-if="!editing" :disabled="!ready" :loading="saving" @click="save(true)">创建并继续添加</el-button>
      <el-button type="primary" :disabled="!ready" :loading="saving" @click="save(false)">{{ editing ? '保存修改' : '创建任务' }}</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
:global(.el-dialog.task-editor) {max-width:94vw;border-radius:16px;padding:20px}
:global(.task-editor .el-dialog__body){max-height:calc(90dvh - 150px);overflow:auto;scrollbar-width:thin;padding:2px 5px}
:global(.task-editor .el-form-item){margin-bottom:15px}
.mode-pick {display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-bottom:20px}
.mode-pick button {border:1px solid var(--el-border-color);border-radius:10px;cursor:pointer;padding:14px;text-align:left;color:var(--el-text-color-primary);background:var(--el-bg-color)}
.mode-pick button[aria-pressed="true"] {background:var(--el-color-primary-light-9);border-color:var(--el-color-primary);color:var(--el-color-primary)}
.mode-pick b {display:flex;align-items:center;gap:7px;font-size:15px}
.mode-pick small {display:block;font-size:12px;line-height:1.55;color:var(--el-text-color-regular);margin-top:6px}

h4 { margin: 14px 0 8px; font-size: 14px; color: var(--el-text-color-primary); border-left: 3px solid var(--el-color-primary); padding-left: 8px; }
h4:first-child { margin-top: 0; }
.two { display: grid; grid-template-columns: 1fr 1fr; gap: 0 18px; }
.two .wide { grid-column: 1 / -1; }
.two :deep(.el-select) { width: 100%; }
.hint { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; margin-top: 3px; }
.two > * {min-width:0}
.scope {display:flex;align-items:center;flex-wrap:wrap;gap:4px 10px}
.cross {color:var(--el-color-warning-dark-2)}
.hint.block { margin: 0 0 10px; }
.nodes { width: 100%; }
.node { display: grid; grid-template-columns: 1fr 170px auto; gap: 8px; margin-bottom: 6px; align-items: center; }
.case-card { border: 1px solid var(--el-border-color-lighter); border-radius: 8px; padding: 10px 14px 0; margin-bottom: 10px; }
.case-head { display: flex; justify-content: space-between; margin-bottom: 4px; }
.locked :deep(.el-select__wrapper) { pointer-events: none; opacity: 0.7; }
@media (max-width: 760px) { .two { grid-template-columns: 1fr; } }
</style>
