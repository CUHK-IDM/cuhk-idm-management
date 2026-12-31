<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import Page from '@/delivery/Layout.vue'
import CaseEdit from './CaseEdit.vue'
import { api, useMe, useLive, loadOptions, codeLabel, STATUS, changed } from './core'

const route = useRoute(),
  router = useRouter(),
  me = useMe()
const project = '/projects/' + route.params.projectId
const opts = ref({ sprints: [], requirements: [] })
const targets = ref([])
const cq = reactive({ sprintId: route.query.sprint || '', requirementId: '', keyword: '', result: '' })
const cases = ref([]),
  casesLoading = ref(false)
const creating = ref(false),
  saving = ref(false),
  taskId = ref(''),
  draft = ref({})
const target = computed(() => targets.value.find((t) => t.id === taskId.value))
const title = (t) => codeLabel(t.code) + ' · ' + t.name
let request = 0
async function loadCases() {
  const seq = ++request
  casesLoading.value = true
  try {
    const rows = await api.get(project + '/cases', {
      sprintId: cq.sprintId || undefined,
      requirementId: cq.requirementId || undefined
    })
    if (seq === request) cases.value = rows
  } finally {
    if (seq === request) casesLoading.value = false
  }
}
const checking = ref(true)
const failed = ref(false)
let generation = 0
async function loadTargets(seq) {
  try {
    const choices = await api.get(project + '/case-targets')
    if (seq === generation) {
      targets.value = choices
      failed.value = false
    }
  } catch {
    if (seq === generation) {
      targets.value = []
      failed.value = true
    }
  } finally {
    if (seq === generation) checking.value = false
  }
}
async function load() {
  const seq = ++generation
  checking.value = !targets.value.length
  loadTargets(seq)
  const options = await loadOptions(route.params.projectId)
  if (seq !== generation) return
  opts.value = options
  if (cq.requirementId && !me.value.can.seeRequirements) cq.requirementId = ''
  else await loadCases()
}
watch(() => [cq.sprintId, cq.requirementId], loadCases)
const enabled = computed(()=>me.value.menus.includes('cases'))
function refresh() {
  if (!me.value.userId) return
  if (!enabled.value) {
    generation++
    request++
    creating.value = false
    return router.replace(project + '/tasks')
  }
  return load()
}
useLive(refresh)
watch(()=>[me.value.userId,enabled.value],refresh,{immediate:true})
function open(row) {
  router.replace({ query: { ...route.query, task: row.task_id, intent: 'cases' } })
}
function create(id = '') {
  taskId.value = id
  draft.value = { name: '', precondition: '', steps: [''], expected: '', importance: 'NORMAL' }
  creating.value = true
}
async function save() {
  if (saving.value || !target.value) return
  const task = target.value
  const steps = draft.value.steps.filter((s) => s.trim())
  if (!draft.value.name.trim() || !steps.length || !draft.value.expected.trim()) {
    ElMessage.warning('请填写用例名称、至少一个测试步骤和预期结果')
    return
  }
  saving.value = true
  try {
    await api.post('/tasks/' + task.id + '/cases', { ...draft.value, steps })
    creating.value = false
    ElMessage.success('测试用例已添加至 ' + codeLabel(task.code) + (task.currentRound ? '，已加入本轮测试' : ''))
    Object.assign(cq, { sprintId: '', requirementId: '', result: '', keyword: codeLabel(task.code) })
    changed()
  } catch {
    // 请求失败时保留表单，允许修正后重新提交。
  } finally {
    saving.value = false
  }
}
const RESULT = { PASS: ['通过', 'success'], FAIL: ['不通过', 'danger'], BLOCKED: ['受阻', 'warning'] }
const IMPORTANCE = { CORE: '核心', NORMAL: '一般' }
const shownCases = computed(() => {
  const kw = cq.keyword.trim().toLowerCase()
  return cases.value.filter(
    (c) =>
      (!kw ||
        (c.name + ' ' + codeLabel(c.task_code) + ' ' + c.task_code + ' ' + c.task_name).toLowerCase().includes(kw)) &&
      (!cq.result || (cq.result === 'NONE' ? !c.last_result : c.last_result === cq.result))
  )
})
const cpage = ref(1)
const pagedCases = computed(() => shownCases.value.slice((cpage.value - 1) * 50, cpage.value * 50))
watch(cq, () => {
  cpage.value = 1
})
watch(shownCases, (rows) => {
  cpage.value = Math.min(cpage.value, Math.max(1, Math.ceil(rows.length / 50)))
})
</script>
<template>
  <Page v-if="enabled" title="测试用例" caption="按任务查看测试步骤和最近结果。点击任务名称可编辑、复制或补充用例。">
    <template #actions>
      <span v-if="me.can.formal && checking" class="delivery-muted">正在加载可添加用例的任务…</span>
      <el-button v-else-if="me.can.formal && failed" @click="load">重新加载可选任务</el-button>
      <el-button v-else-if="me.can.formal" type="primary" icon="Plus" :disabled="!targets.length" @click="create()"
        >新增测试用例</el-button
      >
    </template>
    <p v-if="me.can.formal && !targets.length && !checking && !failed">
      当前没有可添加用例的任务。创建者、项目经理和管辖组长可维护未关闭任务，指定测试人可在待测试或测试中补充本轮用例。<el-button link type="primary" @click="load">刷新</el-button>
    </p>

    <div class="delivery-tools filters">
      <el-select v-model="cq.sprintId" clearable placeholder="全部迭代" aria-label="迭代">
        <el-option v-for="s in opts.sprints" :key="s.id" :label="s.name" :value="s.id" />
      </el-select>
      <el-select
        v-if="me.can.seeRequirements"
        v-model="cq.requirementId"
        clearable
        filterable
        placeholder="全部需求"
        aria-label="所属需求"
        style="width: 190px">
        <el-option label="内部安排（无需求）" value="INTERNAL" />
        <el-option v-for="r in opts.requirements" :key="r.id" :label="r.code + ' ' + r.name" :value="r.id" />
      </el-select>
      <el-select v-model="cq.result" clearable placeholder="最近结果" aria-label="最近测试结果">
        <el-option label="尚未测试" value="NONE" />
        <el-option v-for="(v, k) in RESULT" :key="k" :label="v[0]" :value="k" />
      </el-select>
      <el-input
        v-model="cq.keyword"
        clearable
        placeholder="搜索用例或任务"
        prefix-icon="Search"
        style="width: 200px"
        aria-label="搜索用例" />
      <span class="delivery-muted">共 {{ shownCases.length }} 条用例</span>
    </div>
    <el-table :data="pagedCases" v-loading="casesLoading" empty-text="没有测试用例">
      <el-table-column type="expand">
        <template #default="{ row }">
          <div class="case-detail">
            <p v-if="row.precondition"><b>前置条件：</b>{{ row.precondition }}</p>
            <ol>
              <li v-for="(s, i) in row.steps" :key="i">{{ s }}</li>
            </ol>
            <p><b>预期结果：</b>{{ row.expected }}</p>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="用例" prop="name" min-width="220">
        <template #default="{ row }"
          >{{ row.name
          }}<el-tag v-if="row.added_in_test" size="small" effect="plain" style="margin-left: 6px"
            >测试补充</el-tag
          ></template
        >
      </el-table-column>
      <el-table-column label="重要程度" width="88"
        ><template #default="{ row }">{{ IMPORTANCE[row.importance] || '—' }}</template></el-table-column
      >
      <el-table-column label="所属任务" min-width="200">
        <template #default="{ row }"
          ><el-button link type="primary" @click="open(row)"
            >{{ codeLabel(row.task_code) }} {{ row.task_name }}</el-button
          ></template
        >
      </el-table-column>
      <el-table-column v-if="me.can.seeRequirements" label="需求" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.requirement_name || '内部安排' }}</template>
      </el-table-column>
      <el-table-column label="迭代" prop="sprint_name" width="120" show-overflow-tooltip />
      <el-table-column label="最近结果" width="96">
        <template #default="{ row }">
          <el-tag v-if="row.last_result" size="small" :type="RESULT[row.last_result]?.[1]">{{
            RESULT[row.last_result]?.[0]
          }}</el-tag>
          <span v-else class="muted">尚未测试</span>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-if="shownCases.length > 50"
      v-model:current-page="cpage"
      :page-size="50"
      layout="total, prev, pager, next"
      :total="shownCases.length"
      class="pager" />
    <el-dialog
      v-model="creating"
      title="新增测试用例"
      width="min(640px, 94vw)"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
      :close-on-press-escape="!saving"
      :show-close="!saving">
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="所属任务" required>
          <el-select
            v-model="taskId"
            filterable
            clearable
            placeholder="按任务编号或名称选择已有任务"
            aria-label="选择所属任务"
            style="width: 100%">
            <el-option
              v-for="t in targets"
              :key="t.id"
              :value="t.id"
              :label="title(t) + ' · ' + t.sprint_name + ' · ' + t.case_count + ' 条用例'" />
          </el-select>
        </el-form-item>
        <el-alert
          v-if="target"
          :closable="false"
          type="info"
          :title="
            STATUS[target.status]?.name +
            ' · ' +
            (target.currentRound ? '测试人补充的用例会立即加入本轮测试。' : '保留现有测试快照，下次提测时包含此用例。')
          " />
        <CaseEdit v-if="creating" :model-value="draft" />
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="creating = false">取消</el-button>
        <el-button type="primary" :disabled="!target" :loading="saving" @click="save">保存用例</el-button>
      </template>
    </el-dialog>
  </Page>
</template>
<style scoped>
.filters {
  gap: 10px;
  margin-bottom: 16px;
  justify-content: flex-start;
}
.filters .el-select {
  width: 160px;
}
.case-detail {
  padding: 4px 50px;
  font-size: 13px;
  line-height: 1.8;
}
.pager {
  margin-top: 14px;
  justify-content: flex-end;
}
.muted {
  color: var(--el-text-color-secondary);
}
.el-alert {
  margin-bottom: 16px;
}
</style>
