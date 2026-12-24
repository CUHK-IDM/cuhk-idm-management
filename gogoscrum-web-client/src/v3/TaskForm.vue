<script setup>
// 新建 / 修改工作任务（6.3）。新建时可同时添加计划节点、测试用例和附件。
import { ref, reactive, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import dayjs from 'dayjs'
import Tinymce from '@/components/common/Tinymce.vue'
import PersonSelect from './PersonSelect.vue'
import CaseEdit from './CaseEdit.vue'
import Attach from './Attach.vue'
import { api, loadOptions, loadPeople, iso, ymd, changed, REQ_STATUS } from './core'
const props = defineProps({
  modelValue: Boolean,
  task: Object,
  requirementId: String,
  sprintId: String
})
const emit = defineEmits(['update:modelValue', 'saved'])
const route = useRoute()
const p = route.params.projectId
const editing = computed(() => !!props.task)
const opts = ref({ sprints: [], teams: [], requirements: [] })
const people = ref([])
const saving = ref(false)
const teamTouched = ref(false)
const blank = () => ({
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
const original = ref({})
const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) return
    Object.assign(f, blank())
    teamTouched.value = false
    ;[opts.value, people.value] = await Promise.all([loadOptions(p), loadPeople(p)])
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
      defaultDue()
    }
  }
)
function defaultDue() {
  const s = opts.value.sprints.find((x) => x.id === f.sprintId)
  if (s?.end_date) f.dueTime = dayjs(s.end_date).hour(18).minute(0).second(0).toDate()
}
watch(
  () => f.requirementId,
  (id) => {
    if (editing.value || !id) return
    const req = opts.value.requirements.find((r) => r.id === id)
    if (req?.sprint_id) f.sprintId = req.sprint_id
  }
)
watch(
  () => f.sprintId,
  () => !editing.value && defaultDue()
)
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
    name: f.name,
    requirementId: f.requirementId || null,
    sprintId: f.sprintId || null,
    ownerId: f.ownerId || null,
    collaboratorIds: f.collaboratorIds,
    teamId: f.teamId || null,
    testerId: f.testerId || null,
    plannedStart: iso(f.plannedStart),
    dueTime: iso(f.dueTime),
    priority: f.priority,
    description: f.description,
    criteria: f.criteria,
    milestones: f.milestones.map((m) => ({ id: m.id, name: m.name, plannedDate: ymd(m.plannedDate) }))
  }
  if (editing.value) return { ...base, revision: props.task.revision, reason: f.reason }
  return {
    ...base,
    cases: f.cases.map((c) => ({ ...c, steps: c.steps.filter((s) => s && s.trim()) })),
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
  <el-dialog v-model="visible" :title="editing ? '修改工作任务' : '新建工作任务'" width="760px" top="5vh" :close-on-click-modal="false" class="v3-form-dialog" append-to-body>
    <el-form label-position="top" :model="f" @submit.prevent>
      <h4>基本信息</h4>
      <el-form-item label="任务名称" required>
        <el-input v-model="f.name" maxlength="500" show-word-limit placeholder="用动词开头，例如：实现订单导出接口" />
      </el-form-item>
      <div class="two">
        <el-form-item label="所属需求" required>
          <el-select v-model="f.requirementId" filterable :disabled="editing && task.status !== 'TODO'" placeholder="选择需求">
            <el-option label="内部安排（不属于任何需求）" value="" />
            <el-option v-for="r in opts.requirements" :key="r.id" :label="reqLabel(r)" :value="r.id" />
          </el-select>
          <div class="hint">只列出设计已归档的需求；{{ editing && task.status !== 'TODO' ? '已开始的任务不能更换需求' : '不属于需求的工作选「内部安排」' }}</div>
        </el-form-item>
        <el-form-item label="所属迭代" required>
          <el-select v-model="f.sprintId" placeholder="选择迭代">
            <el-option v-for="s in opts.sprints" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
          <div class="hint">选择需求时默认取需求所在迭代，可以修改</div>
        </el-form-item>
      </div>
      <h4>人员</h4>
      <div class="two">
        <el-form-item label="负责人" required>
          <PersonSelect v-model="f.ownerId" :roles="['DEV', 'TEST', 'LEAD', 'PM']" placeholder="对任务结果负责的人" />
        </el-form-item>
        <el-form-item label="协助人">
          <PersonSelect v-model="f.collaboratorIds" multiple :exclude="f.ownerId ? [f.ownerId] : []" placeholder="一起完成任务的人，可提交进展和确认完成" />
        </el-form-item>
        <el-form-item label="所属小组" required>
          <el-select v-model="f.teamId" placeholder="默认取负责人的主小组" @change="teamTouched = true">
            <el-option v-for="t in opts.teams" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="测试人">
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
      <h4>时间</h4>
      <div class="two">
        <el-form-item label="计划开始">
          <el-date-picker v-model="f.plannedStart" type="date" placeholder="不填则按创建当天显示在时间轴上" style="width: 100%" />
        </el-form-item>
        <el-form-item label="截止时间" required>
          <el-date-picker v-model="f.dueTime" type="datetime" format="YYYY-MM-DD HH:mm" placeholder="超过该时间仍未确认完成显示为延期" style="width: 100%" />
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
      <el-form-item v-if="needReason" label="修改原因" required>
        <el-input v-model="f.reason" maxlength="500" placeholder="截止时间或负责人变更须说明原因，将记录在任务时间轴中" />
        <div class="hint">首次截止时间作为基线保留，总览时间轴会同时显示基线和当前截止时间</div>
      </el-form-item>
      <h4>内容</h4>
      <el-form-item label="任务描述" :required="!editing">
        <Tinymce v-model="f.description" :height="220" menubar="" toolbar="bold italic forecolor | bullist numlist | link image table | code" />
        <div class="hint">写清做什么、怎么做、涉及哪些模块或文件</div>
      </el-form-item>
      <el-form-item label="通过条件" required>
        <el-input v-model="f.criteria" type="textarea" :rows="3" maxlength="5000" placeholder="列出可以检查的结果，每行一条。例如：导出文件只包含当前筛选结果" />
      </el-form-item>
      <el-form-item label="计划节点">
        <div class="nodes">
          <div v-for="(m, i) in f.milestones" :key="i" class="node">
            <el-input v-model="m.name" :disabled="m.done" maxlength="100" placeholder="节点名称，例如：接口联调完成" :aria-label="'第 ' + (i + 1) + ' 个节点名称'" />
            <el-date-picker v-model="m.plannedDate" :disabled="m.done" type="date" placeholder="计划日期" :aria-label="'第 ' + (i + 1) + ' 个节点日期'" />
            <el-tag v-if="m.done" type="success" size="small">已完成</el-tag>
            <el-button v-else link type="danger" :aria-label="'删除节点 ' + (m.name || i + 1)" @click="f.milestones.splice(i, 1)">删除</el-button>
          </div>
          <el-button link type="primary" icon="Plus" @click="addNode">添加计划节点</el-button>
          <div class="hint">用来拆分较长的任务，在总览时间轴上显示为菱形；日期须在计划开始和截止时间之间</div>
        </div>
      </el-form-item>
      <el-form-item v-if="!editing" label="附件">
        <Attach v-model="f.files" />
      </el-form-item>
      <template v-if="!editing">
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
      <el-button v-if="!editing" :loading="saving" @click="save(true)">创建并继续添加</el-button>
      <el-button type="primary" :loading="saving" @click="save(false)">{{ editing ? '保存修改' : '创建任务' }}</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
h4 { margin: 14px 0 8px; font-size: 14px; color: var(--el-text-color-primary); border-left: 3px solid var(--el-color-primary); padding-left: 8px; }
h4:first-child { margin-top: 0; }
.two { display: grid; grid-template-columns: 1fr 1fr; gap: 0 18px; }
.two .wide { grid-column: 1 / -1; }
.two :deep(.el-select) { width: 100%; }
.hint { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; margin-top: 3px; }
.hint.block { margin: 0 0 10px; }
.nodes { width: 100%; }
.node { display: grid; grid-template-columns: 1fr 170px auto; gap: 8px; margin-bottom: 6px; align-items: center; }
.case-card { border: 1px solid var(--el-border-color-lighter); border-radius: 8px; padding: 10px 14px 0; margin-bottom: 10px; }
.case-head { display: flex; justify-content: space-between; margin-bottom: 4px; }
.locked :deep(.el-select__wrapper) { pointer-events: none; opacity: 0.7; }
@media (max-width: 760px) { .two { grid-template-columns: 1fr; } }
</style>
