<script setup>
import { ref, computed, watch, defineAsyncComponent } from 'vue'
import Plan from './Plan.vue'
import Suggestions from './Suggestions.vue'
import { ElMessage } from 'element-plus'
import { useTeam, can, post, get, fmt } from './shared'
const TestRunEdit = defineAsyncComponent(() => import('@/views/testing/TestRunEdit.vue'))
const props = defineProps({ actions: Object, item: Object, projectId: String, initialAction: String, dirty: Boolean })
const emit = defineEmits(['changed'])
const { members, teams, member, me, actions: projectActions } = useTeam()
const mode = ref(''),
  log = ref({}),
  form = ref({ codeChange: true }),
  busy = ref(false)
const stage = computed(() => props.item.issueGroup?.stage)
const id = computed(() => props.item.id)
const round = computed(() => log.value.issue_delivery?.[0]?.round_no || 1)
const latest = computed(() => log.value.issue_delivery?.[0])
const needsRun = computed(() => !!latest.value?.code_change || props.item.type === 'BUG')
const execution = computed(() => log.value.latestExecution?.[0])
const options = ref(),
  running = ref(),
  picked = ref(),
  planId = ref()
const matchingPlans = computed(() => options.value?.plans.filter((x) => x.test_case_id === picked.value) || [])
const fixedCase = computed(() => props.item.testCase?.id)
const fixedPlan = computed(() => props.item.testPlan?.id)
async function prepareRun() {
  if (!saved() || busy.value) return
  busy.value = true
  try {
    const { data } = await get('/api/issues/' + id.value + '/test-options')
    picked.value = fixedCase.value || (data.cases.length === 1 ? data.cases[0].id : undefined)
    planId.value = fixedPlan.value
    options.value = data
  } finally {
    busy.value = false
  }
}
function execute() {
  if (!picked.value || !options.value.cases.some((c) => c.id === picked.value))
    return ElMessage.warning('请选择可用的测试用例')
  if (planId.value && !matchingPlans.value.some((i) => i.id === planId.value))
    return ElMessage.warning('该用例不在指定的计划中')
  running.value = { caseId: picked.value, plan: planId.value || undefined, issue: id.value, round: round.value }
  options.value = null
}
async function recorded(run) {
  running.value = null
  await load()
  if (run.status === 'SUCCESS' && log.value.runs?.some((r) => r.id === run.id)) {
    open('QA')
    form.value.runId = run.id
    form.value.note = run.result || '测试通过'
  } else if (run.status === 'FAILED') {
    open('reject')
    form.value.note =
      run.result ||
      run.stepResults
        ?.filter((s) => s.status === 'FAILED')
        .map((s) => s.result)
        .filter(Boolean)
        .join('、') ||
      ''
  }
}
const requirements = ref([])
const started = ref(false)
get('/api/projects/' + props.projectId + '/requirements').then(
  ({ data }) => (requirements.value = data.filter((i) => i.requirement_status !== 'UNPLANNED'))
)
const block = computed(() => log.value.issue_blocker?.find((b) => !b.closed_at))
const timeline = computed(() =>
  ['issue_review', 'issue_acceptance', 'issue_stage_history', 'issue_blocker']
    .flatMap((k) => (log.value[k] || []).map((x) => ({ ...x, category: k })))
    .sort((a, b) => Date.parse(b.created_at) - Date.parse(a.created_at))
)
const labels = { TODO: '未开始', DEV: '进行中', REVIEW: '评审中', TEST: '待验证', DONE: '已完成' }
const title = {
  delivery: '提交测试',
  reject: '退回修改',
  QA: '测试通过',

  return: '重新打开',
  blockers: '阻塞处理'
}
async function load() {
  if (id.value) log.value = (await get('/api/issues/' + id.value + '/delivery')).data
}
watch([id, () => props.item.revision], load, { immediate: true })
function saved() {
  if (props.dirty) ElMessage.warning('卡片有未保存的修改，请先保存，再继续操作')
  return !props.dirty
}
async function start() {
  if (!saved()) return
  if (!props.item.sprint?.id || props.item.sprint.backlog) return ElMessage.warning('请先安排迭代并保存')
  const { data } = await get('/api/projects/' + props.projectId)
  const group = data.issueGroups.find((g) => g.stage === 'DEV')
  await post('/api/issues/' + id.value + '/move/' + group.id + '?revision=' + props.item.revision)
  emit('changed')
}
watch([me, log], () => {
  if (!me.value || started.value || !props.initialAction || !log.value.issue_delivery) return
  started.value = true
  const a = props.initialAction
  if ((a === 'delivery' && !props.actions.canSubmit) || (a === 'return' && stage.value === 'DONE' && !props.actions.canReopen)) return
  if (can(me.value) && ['delivery', 'QA', 'reject', 'return'].includes(a)) open(a)
  else ElMessage.warning('当前账号无权执行这项操作')
})
function open(k) {
  if (!saved()) return
  if (k === 'QA' && needsRun.value && !log.value.runs?.length) return prepareRun()
  mode.value = k
  form.value = {
    runId: k === 'QA' && needsRun.value && log.value.runs?.length === 1 ? log.value.runs[0].id : undefined,
    kind: k === 'reject' ? 'QA' : k,
    passed: k === 'blockers' ? !!block.value : k !== 'reject',
    codeChange: true,
    checksPassed: false,
    note:
      k === 'reject' && execution.value?.status === 'FAILED'
        ? execution.value.result || ''
        : k === 'QA' && needsRun.value
          ? '测试通过'
          : '',
    revision: props.item.revision
  }
}
async function save() {
  if (!saved() || busy.value) return
  const action = ['QA', 'reject'].includes(mode.value) ? 'acceptances' : mode.value
  busy.value = true
  try {
    await post('/api/issues/' + id.value + '/' + action, form.value)
    ElMessage.success('记录已保存')
    mode.value = ''
    emit('changed')
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <section class="flow-box">
    <Plan :project-id="projectId" :item="item" :actions="actions" :members="members" :dirty="dirty" :requests="log.issue_delay_request" @changed="emit('changed',true)"/>
    <div class="delivery-grid" v-if="id || item.type === 'BUG' || projectActions.tiered">
      <div v-if="id || projectActions.tiered">
        <label>负责小组</label
        ><el-select :disabled="!!id && !actions.canEdit" v-model="item.teamId" clearable placeholder="未分组（可选）"
          ><el-option v-for="t in teams.filter(t => !projectActions.tiered || projectActions.canConfigure || projectActions.managedTeams.includes(t.id) || item.teamId === t.id)" :key="t.id" :value="t.id" :label="t.name"
        /></el-select>
      </div>
      <div v-if="id || item.type === 'BUG' || projectActions.tiered">
        <label>所属需求</label>
        <el-select
          clearable
          filterable
          v-model="item.requirementId"
          :disabled="!!id && (!actions.canEdit || stage !== 'TODO')"
          placeholder="独立工作">
          <el-option v-for="i in requirements" :key="i.id" :label="i.name" :value="i.id"
        /></el-select>
      </div>
      <template v-if="item.type === 'BUG'">
        <div>
          <label>严重程度</label
          ><el-select v-model="item.severity"
            ><el-option
              v-for="(n, k) in { BLOCKER: '阻断', MAJOR: '严重', NORMAL: '一般', MINOR: '轻微' }"
              :key="k"
              :label="n"
              :value="k"
          /></el-select>
        </div>
        <div><label>影响版本</label><el-input v-model="item.affectedVersion" /></div>
        <div class="delivery-wide">
          <p v-if="item.severity === 'BLOCKER'" style="color: var(--el-color-danger)">
            此缺陷关闭前，项目内的版本均不能上线。
          </p>
          <el-input
            v-model="item.bugDetails"
            type="textarea"
            :rows="3"
            placeholder="环境、复现步骤、预期结果、实际表现及相关日志" />
        </div>
      </template>
    </div>
    <template v-if="id">
      <el-divider style="margin: 16px 0" />
      <div class="flex items-center justify-between">
        <b
          >{{ labels[stage] }}<span v-if="round > 1"> · 第 {{ round }} 轮</span></b
        >
        <div>
          <el-tag v-for="v in log.versions" :key="v.id" size="small">{{ v.version_no }}</el-tag>
        </div>
      </div>
      <div class="delivery-muted" v-if="latest?.submitter">
        自测通过 · {{ latest.self_test }} · {{ latest.artifact }}
        {{ latest.build_no ? ' · 构建 ' + latest.build_no : '' }}
      </div>
      <div v-if="block" style="color: var(--el-color-danger)">
        阻塞 · {{ block.reason }} · {{ member(block.helper_id) }} · {{ fmt(block.until_at) }}
      </div>
      <div v-if="stage === 'TEST' && execution" class="delivery-muted">
        本轮最近一次 · {{ execution.name }} ·
        {{ { SUCCESS: '通过', FAILED: '失败', BLOCKED: '阻塞', SKIPPED: '跳过' }[execution.status] }}　{{
          execution.result
        }}
      </div>
      <div class="buttons" v-if="can(me)">
        <Suggestions v-if="actions.canSuggest" :project-id="projectId" :item="item" />
        <el-button v-if="actions.canStart" size="small" type="primary" @click="start">{{
          item.owner?.id ? '开始处理' : '领取并开始'
        }}</el-button>
        <el-button v-if="actions.canSubmit" type="primary" size="small" @click="open('delivery')">提交测试</el-button>
        <el-button
          v-if="stage === 'TEST' && needsRun"
          size="small"
          :loading="busy"
          :type="log.runs?.length ? 'default' : 'primary'"
          @click="prepareRun"
          >{{ execution ? '重新执行' : '去执行测试' }}</el-button
        >
        <el-button
          v-if="stage === 'TEST' && (!needsRun || log.runs?.length)"
          size="small"
          type="primary"
          @click="open('QA')"
          >测试通过</el-button
        >
        <el-button v-if="stage === 'TEST'" size="small" @click="open('reject')">退回修改</el-button>
        <el-dropdown v-if="actions.canReopen" trigger="click" @command="open">
          <el-button size="small">更多操作</el-button>
          <template #dropdown
            ><el-dropdown-menu
              ><el-dropdown-item command="return">重新打开</el-dropdown-item></el-dropdown-menu
            ></template
          >
        </el-dropdown>
        <el-button v-if="actions.canProgress && stage !== 'DONE'" size="small" @click="open('blockers')">{{
          block ? '解除阻塞' : '标记阻塞'
        }}</el-button>
      </div>
      <details>
        <summary>流转与验收记录（{{ timeline.length }}）</summary>
        <p v-for="s in log.submission_history" :key="s.id">
          第 {{ s.round_no }} 轮提测 · {{ member(s.submitter) }} · {{ s.self_test }} {{ s.artifact }} {{ s.build_no }}
        </p>
        <p v-for="e in timeline" :key="e.category + e.id">
          {{ fmt(e.created_at) }} · {{ String(e.actor) === '0' ? '系统' : member(e.actor) }} ·
          {{
            e.old_owner || e.new_owner ? member(e.old_owner) + ' → ' + member(e.new_owner) + ' ' + (e.change_reason || '') : e.new_stage
              ? labels[e.old_stage] + ' → ' + labels[e.new_stage]
              : e.reason
                ? '阻塞'
                : (e.kind === 'QA' ? '测试' : e.kind === 'PRODUCT' ? '验收' : '评审') + (e.passed ? '通过' : '退回')
          }}
          {{ e.note || e.reason }}
          <span v-if="e.closed_at">
            · {{ fmt(e.closed_at) }} 已解除 {{ e.resolved_by ? member(e.resolved_by) : '' }} {{ e.resolution }}</span
          >
        </p>
      </details>
    </template>
  </section>
  <el-dialog
    v-if="options"
    :model-value="true"
    title="选择本轮测试用例"
    width="min(480px,94vw)"
    append-to-body
    @close="options = null">
    <el-form label-position="top">
      <el-form-item label="测试用例" required>
        <el-select
          v-model="picked"
          :disabled="!!fixedCase"
          filterable
          placeholder="按名称查找"
          @change="planId = fixedPlan">
          <el-option v-for="c in options.cases" :key="c.id" :value="c.id" :label="'TC-' + c.code + ' · ' + c.name" />
        </el-select>
      </el-form-item>
      <el-alert
        v-if="!options.cases.length"
        type="warning"
        :closable="false"
        title="暂无匹配用例，请先在用例库建立用例，或检查计划内的用例。" />
      <el-form-item v-if="picked" label="测试计划">
        <el-select v-model="planId" :disabled="!!fixedPlan" filterable clearable placeholder="单独执行，不加入计划">
          <el-option v-for="t in matchingPlans" :key="t.id" :value="t.id" :label="t.name" />
        </el-select>
      </el-form-item>
      <p class="delivery-muted">结果将关联当前任务的第 {{ round }} 轮提测。需要生成发布报告时，请选择测试计划。</p>
    </el-form>
    <template #footer>
      <el-button @click="options = null">取消</el-button>
      <el-button type="primary" :disabled="!picked || !options.cases.length" @click="execute">开始测试</el-button>
    </template>
  </el-dialog>
  <TestRunEdit
    v-if="running"
    :test-case-id="running.caseId"
    :test-plan-id="running.plan"
    :issue-id="running.issue"
    :issue-round="Number(running.round)"
    @testRunSaved="recorded"
    @testRunClosed="running = null" />
  <el-dialog
    v-if="mode"
    :model-value="true"
    :title="title[mode]"
    width="min(520px,94vw)"
    append-to-body
    @close="mode = ''">
    <el-form label-position="top">
      <el-alert
        v-if="mode === 'return'"
        type="warning"
        :closable="false"
        title="重新打开后需要重新测试。所属需求如已验收，需要再次验收。关联的未上线版本需要重新确认范围。" />
      <template v-if="mode === 'delivery'"
        ><el-switch v-model="form.codeChange" active-text="代码变更" inactive-text="非代码工作" />
        <el-form-item label="成果或合并请求链接"><el-input v-model="form.artifact" /></el-form-item>
        <el-checkbox v-if="form.codeChange" v-model="form.checksPassed"
          >已核对自动化检查结果，全部通过</el-checkbox
        ></template
      >
      <el-form-item v-if="mode === 'delivery'" label="测试环境或构建号（选填）"
        ><el-input v-model="form.buildNo"
      /></el-form-item>
      <el-form-item
        v-if="mode === 'QA' && form.passed"
        :label="
          latest?.code_change || item.type === 'BUG'
            ? '关联通过的测试执行记录（必填）'
            : '关联通过的测试执行记录（选填）'
        "
        ><el-select filterable v-model="form.runId" no-data-text="请先执行本轮测试，并检查计划和用例是否匹配"
          ><el-option
            v-for="run in log.runs"
            :key="run.id"
            :value="run.id"
            :label="'TC-' + run.code + ' · ' + fmt(run.created_time) + ' ' + (run.result || '')" /></el-select
      ></el-form-item>
      <template v-if="mode === 'blockers' && !block"
        ><el-form-item label="协助人"
          ><el-select v-model="form.helperId"
            ><el-option
              v-for="m in members.filter(can)"
              :key="m.id"
              :value="m.user_id"
              :label="m.nickname" /></el-select></el-form-item
        ><el-form-item label="预计解决时间"
          ><el-date-picker type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" v-model="form.untilAt" /></el-form-item
      ></template>
      <el-form-item
        :label="
          mode === 'delivery'
            ? '自测范围与结果（必填）'
            : mode === 'reject'
              ? '退回原因（必填）'
              : '操作说明或验证结论（必填）'
        "
        ><el-input type="textarea" :rows="3" v-model="form.note"
      /></el-form-item>
    </el-form>
    <template #footer
      ><el-button @click="mode = ''">取消</el-button
      ><el-button type="primary" :loading="busy" @click="save">{{
        mode === 'delivery' ? '提交测试' : mode === 'QA' ? '确认通过' : '保存记录'
      }}</el-button></template
    >
  </el-dialog>
</template>
<style scoped>
.delivery-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 18px;
}
.delivery-grid label {
  display: block;
  font-size: 13px;
  margin-bottom: 4px;
}
.delivery-grid .el-select {
  width: 100%;
}
.delivery-wide {
  grid-column: 1/-1;
}
.delivery-muted {
  font-size: 13px;
  line-height: 1.8;
  overflow-wrap: anywhere;
}
@media (max-width: 680px) {
  .delivery-grid {
    grid-template-columns: 1fr;
  }
}
.flow-box {
  padding: 16px;
  background: var(--el-fill-color-extra-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  margin-bottom: 16px;
}
.buttons {
  margin: 12px 0;
}
summary {
  cursor: pointer;
  font-size: 13px;
  color: var(--el-color-primary);
}
details p {
  font-size: 12px;
  line-height: 1.8;
  overflow-wrap: anywhere;
}
</style>
