<script setup>
import RelatedDiscussions from './RelatedDiscussions.vue'
// 需求详情（9.2）：概览 / 需求设计（编写、评审、历史版本）/ 任务 / 变更记录。
import { ref, reactive, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import dayjs from 'dayjs'
import Tinymce from '@/components/common/Tinymce.vue'
import Page from '@/delivery/Layout.vue'
import Attach from './Attach.vue'
import PersonSelect from './PersonSelect.vue'
import ReqForm from './ReqForm.vue'
import TaskForm from './TaskForm.vue'
import RemoveIssue from './RemoveIssue.vue'
import { api, useMe, useLive, loadOptions, changed, REQ_STATUS, STATUS, PRIORITY, day, full, time, iso } from './core'
const route = useRoute()
const router = useRouter()
const identity = useMe()
const testing = computed(() => identity.value.menus.includes('cases'))
const p = route.params.projectId
const id = route.params.reqId
const r = ref(null)
const tab = ref(route.query.tab || 'overview')
async function load() {
  try {
    r.value = await api.get('/requirements/' + id)
    fillEditor()
  } catch {
    router.replace('/projects/' + p + '/requirements')
  }
}
load()
useLive(() => !dirty.value && load())
watch(tab, (v) => router.replace({ query: { ...route.query, tab: v } }))
const a = computed(() => r.value?.actions || {})
const STEPS = computed(() => [
  ['DESIGNING', '编写设计'],
  ['REVIEWING', '设计评审'],
  ['DESIGNED', '设计归档'],
  ['IN_PROGRESS', '任务实施'],
  ['DONE', '已完成']
].filter(([state]) => state !== 'REVIEWING' || a.value.reviewEnabled))
const step = computed(() => STEPS.value.findIndex((s) => s[0] === r.value?.status))
const latest = computed(() => r.value?.designs?.[0])
const approved = computed(() => r.value?.designs?.find((d) => d.state === 'APPROVED'))

// ---------- 编写设计 ----------
const editor = reactive({ content: '', note: '', files: [] })
const dirty = ref(false)
const nextVersion = computed(() => {
  const l = latest.value
  if (!l) return 1
  return l.state === 'DRAFT' ? l.version : l.version + 1
})
const rejected = computed(() => (latest.value?.state === 'REJECTED' ? latest.value : null))
function fillEditor() {
  if (dirty.value || !r.value) return
  const l = latest.value
  const src = l && ['DRAFT', 'REJECTED'].includes(l.state) ? l : approved.value
  editor.content = src?.content || ''
  editor.note = l?.state === 'DRAFT' ? l.change_note || '' : ''
  editor.files = src?.files || []
}
watch(() => [editor.content, editor.note, editor.files.length], () => (writing.value ? (dirty.value = true) : null))
const writing = ref(false)
function startWriting() {
  tab.value = 'design'
  writing.value = true
}
const busy = ref(false)
async function call(fn, msg) {
  busy.value = true
  try {
    r.value = await fn()
    changed()
    if (msg) ElMessage.success(msg)
    return true
  } catch {
    return false
  } finally {
    busy.value = false
  }
}
const designBody = () => ({ revision: r.value.revision, content: editor.content, changeNote: editor.note, fileIds: editor.files.map((f) => f.id) })
async function saveDraft() {
  if (await call(() => api.put('/requirements/' + id + '/design', designBody()), '草稿已保存')) dirty.value = false
}
async function submitDesign() {
  if (await call(() => api.post('/requirements/' + id + '/design/submit', designBody()), !a.value.reviewEnabled || a.value.selfReview ? '设计已归档，可以拆解任务' : '已提交评审')) {
    dirty.value = false
    writing.value = false
    fillEditor()
  }
}

// ---------- 评审、变更、关闭 ----------
const dlg = ref('')
const reason = ref('')
const DLG = {
  approve: ['评审通过并归档', '评审意见', '选填，例如：方案可行，注意导出上限', '通过并归档'],
  reject: ['打回设计', '打回原因', '至少 5 个字，说明需要修改的地方', '打回'],
  change: ['发起需求变更', '变更原因', '说明为什么要变更；需求将回到「待设计」，由负责人修改后重新提交', '发起变更'],
  close: ['关闭需求', '关闭原因', '关闭后未完成的任务会一并取消', '关闭需求']
}
function openDlg(k) {
  reason.value = ''
  dlg.value = k
}
async function submitDlg() {
  const k = dlg.value
  const path = { approve: '/design/approve', reject: '/design/reject', change: '/change', close: '/close' }[k]
  const body = k === 'approve' || k === 'reject' ? { revision: r.value.revision, note: reason.value } : { revision: r.value.revision, reason: reason.value }
  if (await call(() => api.post('/requirements/' + id + path, body), DLG[k][0] + '完成')) {
    dlg.value = ''
    if (k === 'change') startWriting()
  }
}
const editing = ref(false)
const creatingTask = ref(false)

// ---------- 拆解任务 ----------
const splitting = ref(false)
const rows = ref([])
const sprints = ref([])
const teams = ref([])
function blankRow() {
  const s = sprints.value.find((x) => x.id === r.value.sprint_id)
  return {
    name: '',
    ownerId: null,
    collaboratorIds: [],
    plannedStart: null,
    dueTime: s?.end_date ? dayjs(s.end_date).hour(18).minute(0).second(0).toDate() : null,
    criteria: '',
    teamId: '',
    sprintId: r.value.sprint_id
  }
}
async function openSplit() {
  const o = await loadOptions(p)
  sprints.value = o.sprints
  teams.value = o.teams
  rows.value = [blankRow(), blankRow(), blankRow()]
  splitting.value = true
}
async function submitSplit() {
  const list = rows.value.filter((x) => x.name.trim())
  if (!list.length) return ElMessage.warning('请至少填写一行任务名称')
  const body = {
    tasks: list.map((x) => ({
      name: x.name,
      ownerId: x.ownerId || null,
      collaboratorIds: x.collaboratorIds,
      plannedStart: iso(x.plannedStart),
      dueTime: iso(x.dueTime),
      criteria: x.criteria,
      teamId: x.teamId || null,
      sprintId: x.sprintId || null
    }))
  }
  if (await call(() => api.post('/requirements/' + id + '/tasks/batch', body), '已创建 ' + list.length + ' 项任务')) {
    splitting.value = false
    tab.value = 'tasks'
  }
}
const taskStatus = (t) => (t.stage === 'TEST' || t.stage === 'DONE' ? t.sub_status : t.stage)
const openTask = (t) => router.replace({ query: { ...route.query, task: t.id } })
const DESIGN_STATE = { DRAFT: ['草稿', 'info'], SUBMITTED: ['待评审', 'warning'], APPROVED: ['已归档', 'success'], REJECTED: ['已打回', 'danger'] }
const STATE_NAME = { ...Object.fromEntries(Object.entries(REQ_STATUS).map(([k, v]) => [k, v.name])) }
</script>
<template>
  <Page v-if="r" :title="r.code + ' ' + r.name" :caption="'由 ' + r.creator_name + ' 于 ' + day(r.created_time) + ' 创建'">
    <template #actions>
      <el-button link icon="Back" @click="router.push('/projects/' + p + '/requirements')">返回列表</el-button>
      <el-button v-if="a.edit" icon="Edit" @click="editing = true">修改信息</el-button>
      <el-button v-if="a.writeDesign && !writing" type="primary" @click="startWriting">编写设计</el-button>
      <template v-if="a.review">
        <el-button type="success" @click="openDlg('approve')">评审通过</el-button>
        <el-button type="danger" plain @click="openDlg('reject')">打回</el-button>
      </template>
      <el-button v-if="a.split" type="primary" @click="openSplit">拆解任务</el-button>
      <el-button v-if="a.split" @click="creatingTask = true">新建单个任务</el-button>
      <el-button v-if="a.change" @click="openDlg('change')">发起变更</el-button>
      <el-button v-if="a.close" type="danger" plain @click="openDlg('close')">关闭需求</el-button>
      <RemoveIssue kind="requirements" :id="id" @removed="router.replace('/projects/'+p+'/requirements')" />
    </template>
    <div class="delivery-card head">
      <el-steps v-if="r.status !== 'CLOSED'" :active="step" finish-status="success" simple>
        <el-step v-for="[k, n] in STEPS" :key="k" :title="n" />
      </el-steps>
      <el-alert v-else type="info" :closable="false" title="需求已关闭" />
      <el-alert v-if="a.backlog" type="warning" :closable="false" show-icon title="需求还没有安排迭代，请先「修改信息」选择迭代，再提交设计" style="margin-top: 10px" />
      <dl class="facts">
        <div><dt>状态</dt><dd><el-tag :type="REQ_STATUS[r.status]?.tag">{{ REQ_STATUS[r.status]?.name }}</el-tag></dd></div>
        <div><dt>负责人</dt><dd>{{ r.owner_name }}</dd></div>
        <div v-if="a.reviewEnabled"><dt>评审人</dt><dd>{{ r.reviewer_name }}<span v-if="r.owner_id === r.reviewer_id" class="muted">（自评审）</span></dd></div>
        <div><dt>迭代</dt><dd>{{ r.sprint_name }}</dd></div>
        <div v-if="a.reviewEnabled"><dt>设计截止</dt><dd :class="{ late: r.design_overdue }">{{ full(r.design_due) }}</dd></div>
        <div v-if="a.reviewEnabled"><dt>需求截止</dt><dd>{{ full(r.due_time) }}</dd></div>
        <div><dt>优先级</dt><dd><span class="dot" :style="{ background: PRIORITY[r.priority]?.color }" />{{ PRIORITY[r.priority]?.name }}</dd></div>
        <div><dt>来源</dt><dd>{{ r.source }}</dd></div>
        <div><dt>设计版本</dt><dd>{{ r.design_version ? '第 ' + r.design_version + ' 版' : '尚未归档' }}{{ r.design_public ? ' · 对执行人员公开' : '' }}</dd></div>
        <div><dt>任务</dt><dd>{{ r.task_done }}/{{ r.task_total }} 已完成<span v-if="r.task_overdue" class="late">，{{ r.task_overdue }} 项延期</span></dd></div>
      </dl>
    </div>
    <el-tabs v-model="tab">
      <el-tab-pane label="概览" name="overview">
        <div class="rich" v-html="r.description || '<p class=muted>没有填写需求描述</p>'" />
        <template v-if="r.files.length">
          <h4>附件</h4>
          <Attach :model-value="r.files" readonly />
        </template>
      </el-tab-pane>
      <el-tab-pane :label="'需求设计' + (r.design_version ? '（v' + r.design_version + '）' : '')" name="design">
        <!-- 编写 -->
        <div v-if="writing && a.writeDesign" class="delivery-card">
          <h3>编写第 {{ nextVersion }} 版设计</h3>
          <el-alert v-if="rejected" type="error" :closable="false" show-icon :title="'第 ' + rejected.version + ' 版被打回：' + rejected.review_note" style="margin-bottom: 12px" />
          <el-form label-position="top" @submit.prevent>
            <el-form-item label="设计说明" required>
              <Tinymce v-model="editor.content" :height="420" />
              <div class="hint">写清业务规则、界面与交互、接口与数据、边界情况。设计归档后作为任务拆解和验收的依据。</div>
            </el-form-item>
            <el-form-item label="设计附件"><Attach v-model="editor.files" /></el-form-item>
            <el-form-item :label="'本次修改说明'" :required="nextVersion > 1">
              <el-input v-model="editor.note" maxlength="500" show-word-limit :placeholder="nextVersion > 1 ? '说明相对上一版改了什么，会通知已拆解任务的负责人' : '首版可不填'" />
            </el-form-item>
          </el-form>
          <div class="bar">
            <el-button @click="writing = false">收起</el-button>
            <el-button :loading="busy" @click="saveDraft">保存草稿</el-button>
            <el-button type="primary" :loading="busy" @click="submitDesign">{{ !a.reviewEnabled ? '提交并归档' : a.selfReview ? '提交并归档（自评审）' : '提交评审' }}</el-button>
          </div>
        </div>
        <el-alert v-else-if="a.writeDesign" type="info" :closable="false" show-icon style="margin-bottom: 14px">
          <template #title>需求处于「待设计」，<el-button link type="primary" @click="startWriting">开始编写设计</el-button></template>
        </el-alert>
        <el-alert v-if="a.review" type="warning" :closable="false" show-icon style="margin-bottom: 14px" title="设计已提交，等待你评审：通过即归档并视为需求验收；打回需填写原因" />
        <!-- 历史版本 -->
        <el-empty v-if="!r.designs.length" description="还没有设计" />
        <el-collapse :model-value="r.designs.length ? [r.designs[0].id] : []">
          <el-collapse-item v-for="d in r.designs" :key="d.id" :name="d.id">
            <template #title>
              <span class="ver">第 {{ d.version }} 版</span>
              <el-tag size="small" :type="DESIGN_STATE[d.state]?.[1]">{{ DESIGN_STATE[d.state]?.[0] }}</el-tag>
              <span class="muted ml">{{ d.author_name }} · {{ time(d.submitted_at || d.updated_at) }}</span>
            </template>
            <p v-if="d.change_note" class="note">修改说明：{{ d.change_note }}</p>
            <p v-if="d.review_note" class="note" :class="{ bad: d.state === 'REJECTED' }">{{ d.state === 'REJECTED' ? '打回原因' : '评审意见' }}：{{ d.review_note }}（{{ d.reviewer_name }} · {{ time(d.reviewed_at) }}）</p>
            <div class="rich" v-html="d.content || '<p class=muted>（空）</p>'" />
            <Attach v-if="d.files.length" :model-value="d.files" readonly />
          </el-collapse-item>
        </el-collapse>
      </el-tab-pane>
      <el-tab-pane :label="'任务（' + r.tasks.length + '）'" name="tasks">
        <el-alert v-if="!r.design_version" type="info" :closable="false" title="设计归档后才能拆解任务" style="margin-bottom: 12px" />
        <el-table :data="r.tasks" row-class-name="clickable" @row-click="openTask" empty-text="还没有拆解任务">
          <el-table-column label="编号" prop="code" width="100" />
          <el-table-column label="任务" min-width="220">
            <template #default="{ row }">
              {{ row.name }}
              <el-tag v-if="row.design_changed_from" size="small" type="warning" effect="plain">设计已变更</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="96">
            <template #default="{ row }"><span class="status" :style="{ background: STATUS[taskStatus(row)]?.color }">{{ STATUS[taskStatus(row)]?.name }}</span></template>
          </el-table-column>
          <el-table-column label="负责人" prop="owner_name" width="90" />
          <el-table-column label="截止" width="140">
            <template #default="{ row }"><span :class="{ late: row.is_overdue }">{{ full(row.due_time) }}</span></template>
          </el-table-column>
          <el-table-column label="迭代" prop="sprint_name" width="120" />
        </el-table>
      </el-tab-pane>
      <el-tab-pane label="关联讨论" name="discussions">
        <RelatedDiscussions v-if="tab==='discussions'" kind="REQ" :target="r.id"/>
      </el-tab-pane>
      <el-tab-pane label="变更记录" name="history">
        <el-timeline>
          <el-timeline-item v-for="h in r.history" :key="h.id" :timestamp="time(h.created_at) + ' · ' + (h.actor_name || '系统')">
            <span v-if="h.old_stage || h.new_stage" class="muted">{{ STATE_NAME[h.old_stage] || '新建' }} → {{ STATE_NAME[h.new_stage] || h.new_stage }}　</span>{{ h.note }}
          </el-timeline-item>
        </el-timeline>
      </el-tab-pane>
    </el-tabs>

    <el-dialog :model-value="!!dlg" :title="DLG[dlg]?.[0]" width="520px" append-to-body @close="dlg = ''">
      <el-form label-position="top" @submit.prevent>
        <el-form-item :label="DLG[dlg]?.[1]" :required="dlg !== 'approve'">
          <el-input v-model="reason" type="textarea" :rows="4" maxlength="1000" :placeholder="DLG[dlg]?.[2]" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlg = ''">取消</el-button>
        <el-button :type="dlg === 'close' || dlg === 'reject' ? 'danger' : 'primary'" :loading="busy" @click="submitDlg">{{ DLG[dlg]?.[3] }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="splitting" title="拆解任务" width="1100px" top="5vh" append-to-body :close-on-click-modal="false">
      <p class="hint">每行一项任务，整批一起创建：任一行有错都不会创建，错误会指出第几行。任务描述和计划节点可在详情里补充。<span v-if="testing">确认完成前需补充测试用例。</span></p>
      <el-table :data="rows" class="split-table">
        <el-table-column label="#" type="index" width="40" />
        <el-table-column label="任务名称（必填）" min-width="200">
          <template #default="{ row, $index }"><el-input v-model="row.name" maxlength="500" placeholder="例如：实现导出接口" :aria-label="'第 ' + ($index + 1) + ' 行任务名称'" /></template>
        </el-table-column>
        <el-table-column label="负责人（必填）" width="140">
          <template #default="{ row }"><PersonSelect v-model="row.ownerId" :roles="['DEV', 'TEST', 'LEAD', 'PM']" placeholder="选择" /></template>
        </el-table-column>
        <el-table-column label="协助人" width="150">
          <template #default="{ row }"><PersonSelect v-model="row.collaboratorIds" multiple :exclude="row.ownerId ? [row.ownerId] : []" placeholder="选填" /></template>
        </el-table-column>
        <el-table-column label="计划开始" width="140">
          <template #default="{ row }"><el-date-picker v-model="row.plannedStart" type="date" placeholder="选填" style="width: 100%" /></template>
        </el-table-column>
        <el-table-column label="截止时间（必填）" width="190">
          <template #default="{ row }"><el-date-picker v-model="row.dueTime" type="datetime" format="MM-DD HH:mm" placeholder="选择" style="width: 100%" /></template>
        </el-table-column>
        <el-table-column label="通过条件（必填）" min-width="180">
          <template #default="{ row }"><el-input v-model="row.criteria" maxlength="2000" placeholder="满足什么算完成" /></template>
        </el-table-column>
        <el-table-column v-if="teams.length" label="小组" width="120">
          <template #default="{ row }">
            <el-select v-model="row.teamId" clearable placeholder="负责人所在组">
              <el-option v-for="t in teams" :key="t.id" :label="t.name" :value="t.id" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="迭代" width="130">
          <template #default="{ row }">
            <el-select v-model="row.sprintId">
              <el-option v-for="s in sprints" :key="s.id" :label="s.name" :value="s.id" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column width="50">
          <template #default="{ $index }"><el-button link icon="Delete" aria-label="删除这一行" @click="rows.splice($index, 1)" /></template>
        </el-table-column>
      </el-table>
      <el-button link type="primary" icon="Plus" :disabled="rows.length >= 50" style="margin-top: 8px" @click="rows.push(blankRow())">添加一行</el-button>
      <template #footer>
        <el-button @click="splitting = false">取消</el-button>
        <el-button type="primary" :loading="busy" @click="submitSplit">创建 {{ rows.filter((x) => x.name.trim()).length }} 项任务</el-button>
      </template>
    </el-dialog>
    <ReqForm v-model="editing" :req="r" @saved="(x) => (r = x)" />
    <TaskForm v-model="creatingTask" :requirement-id="r.id" :sprint-id="r.sprint_id" @saved="(t) => (load(), openTask(t))" />
  </Page>
  <div v-else v-loading="true" style="height: 300px" />
</template>
<style scoped>
.head { padding: 14px 18px; }
.facts { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px 18px; margin: 14px 0 0; font-size: 13px; }
.facts dt { color: var(--el-text-color-secondary); font-size: 12px; margin-bottom: 3px; }
.facts dd { margin: 0; }
.late { color: var(--el-color-danger); font-weight: 600; }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 5px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.ml { margin-left: 10px; }
.ver { font-weight: 600; margin-right: 8px; }
.note { background: var(--el-fill-color-lighter); padding: 6px 10px; border-radius: 6px; font-size: 13px; }
.note.bad { background: var(--el-color-danger-light-9); color: var(--el-color-danger); }
.rich { line-height: 1.8; font-size: 14px; overflow-x: auto; }
h3 { margin: 0 0 12px; font-size: 16px; }
h4 { font-size: 13px; margin: 16px 0 6px; }
.hint { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; margin: 3px 0 10px; }
.bar { display: flex; justify-content: flex-end; gap: 8px; }
.status { color: #fff; font-size: 12px; padding: 2px 8px; border-radius: 10px; white-space: nowrap; }
.split-table :deep(.cell) { padding: 0 4px; }
:deep(.clickable) { cursor: pointer; }
@media (max-width: 900px) { .facts { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
