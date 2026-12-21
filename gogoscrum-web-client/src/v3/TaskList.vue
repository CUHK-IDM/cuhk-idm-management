<script setup>
// 任务列表（9.3）与全部用例（只读汇总）。
import { ref, reactive, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Page from '@/delivery/Layout.vue'
import TaskForm from './TaskForm.vue'
import PersonSelect from './PersonSelect.vue'
import { api, useMe, useLive, loadOptions, STATUS, PRIORITY, flags, day, full } from './core'
const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const me = useMe()
const view = ref(route.query.view === 'cases' ? 'cases' : 'tasks')
const opts = ref({ sprints: [], requirements: [], teams: [] })
loadOptions(p).then((o) => (opts.value = o))
const q = reactive({
  sprintId: route.query.sprint || '',
  status: route.query.status ? String(route.query.status).split(',') : [],
  ownerId: route.query.owner || null,
  teamId: '',
  requirementId: route.query.requirement || '',
  flag: route.query.flag || '',
  mine: route.query.mine === '1',
  keyword: ''
})
const rows = ref([])
const loading = ref(false)
const page = ref(1)
const size = ref(50)
async function load() {
  loading.value = true
  try {
    const r = await api.get('/projects/' + p + '/tasks', {
      sprintId: q.sprintId || undefined,
      status: q.status.join(',') || undefined,
      ownerId: q.ownerId || undefined,
      teamId: q.teamId || undefined,
      requirementId: q.requirementId || undefined,
      flag: q.flag || undefined,
      mine: q.mine || undefined,
      keyword: q.keyword.trim() || undefined
    })
    rows.value = r.tasks
    page.value = 1
  } finally {
    loading.value = false
  }
}
let timer
watch(
  () => ({ ...q, status: [...q.status] }),
  () => {
    clearTimeout(timer)
    timer = setTimeout(load, 250)
  },
  { deep: true }
)
load()
useLive(() => (view.value === 'tasks' ? load() : loadCases()))
const paged = computed(() => rows.value.slice((page.value - 1) * size.value, page.value * size.value))
const STATUS_OPTIONS = ['TODO', 'DEV', 'WAIT_TEST', 'TESTING', 'WAIT_ARCHIVE', 'ARCHIVED', 'CANCELLED']
const FLAGS = { overdue: '已延期', dueSoon: '即将到期', blocked: '阻塞中', stale: '停滞（多日无进展）', noCase: '还没有测试用例', risk: '任一风险' }
function open(t) {
  router.replace({ query: { ...route.query, task: t.id } })
}
function reset() {
  Object.assign(q, { sprintId: '', status: [], ownerId: null, teamId: '', requirementId: '', flag: '', mine: false, keyword: '' })
}
const creating = ref(false)
const canCreate = computed(() => me.value.can?.createTask)

// ---------- 全部用例 ----------
const cq = reactive({ sprintId: '', requirementId: '', keyword: '', result: '' })
const cases = ref([])
const casesLoading = ref(false)
async function loadCases() {
  casesLoading.value = true
  try {
    cases.value = await api.get('/projects/' + p + '/cases', { sprintId: cq.sprintId || undefined, requirementId: cq.requirementId || undefined })
  } finally {
    casesLoading.value = false
  }
}
watch(() => [cq.sprintId, cq.requirementId], loadCases)
watch(view, (v) => {
  router.replace({ query: { ...route.query, view: v === 'cases' ? 'cases' : undefined } })
  if (v === 'cases' && !cases.value.length) loadCases()
})
if (view.value === 'cases') loadCases()
const RESULT = { PASS: ['通过', 'success'], FAIL: ['不通过', 'danger'], BLOCKED: ['受阻', 'warning'] }
const IMPORTANCE = { CORE: '核心', NORMAL: '一般' }
const shownCases = computed(() => {
  const kw = cq.keyword.trim().toLowerCase()
  return cases.value.filter(
    (c) =>
      (!kw || (c.name + ' ' + c.task_code + ' ' + c.task_name).toLowerCase().includes(kw)) &&
      (!cq.result || (cq.result === 'NONE' ? !c.last_result : c.last_result === cq.result))
  )
})
const cpage = ref(1)
const pagedCases = computed(() => shownCases.value.slice((cpage.value - 1) * 50, cpage.value * 50))
</script>
<template>
  <Page title="任务" caption="项目中的全部工作任务。点击一行查看详情；「全部用例」汇总每个任务的测试用例和最近一次测试结果。">
    <template #actions>
      <el-button v-if="canCreate" type="primary" icon="Plus" @click="creating = true">新建任务</el-button>
    </template>
    <el-tabs v-model="view">
      <el-tab-pane label="工作任务" name="tasks">
        <div class="delivery-tools filters">
          <el-select v-model="q.sprintId" clearable placeholder="全部迭代" aria-label="迭代">
            <el-option v-for="s in opts.sprints" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
          <el-select v-model="q.status" multiple collapse-tags clearable placeholder="全部状态" aria-label="状态" style="width: 190px">
            <el-option v-for="s in STATUS_OPTIONS" :key="s" :label="STATUS[s].name" :value="s" />
          </el-select>
          <div style="width: 150px"><PersonSelect v-model="q.ownerId" clearable placeholder="全部负责人" /></div>
          <el-select v-if="opts.teams.length" v-model="q.teamId" clearable placeholder="全部小组" aria-label="小组">
            <el-option v-for="t in opts.teams" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
          <el-select v-model="q.requirementId" clearable filterable placeholder="全部需求" aria-label="所属需求" style="width: 190px">
            <el-option label="内部安排（无需求）" value="INTERNAL" />
            <el-option v-for="r in opts.requirements" :key="r.id" :label="r.code + ' ' + r.name" :value="r.id" />
          </el-select>
          <el-select v-model="q.flag" clearable placeholder="风险标记" aria-label="风险标记">
            <el-option v-for="(n, k) in FLAGS" :key="k" :label="n" :value="k" />
          </el-select>
          <el-input v-model="q.keyword" clearable placeholder="搜索编号或名称" prefix-icon="Search" style="width: 190px" aria-label="搜索任务" />
          <el-checkbox v-model="q.mine">只看与我相关</el-checkbox>
          <el-button link @click="reset">清空筛选</el-button>
        </div>
        <el-table :data="paged" v-loading="loading" row-class-name="clickable" @row-click="open" empty-text="没有符合条件的任务">
          <el-table-column label="编号" prop="code" width="100" />
          <el-table-column label="任务" min-width="260">
            <template #default="{ row }">
              <div class="tname">{{ row.name }}</div>
              <div class="tflags">
                <el-tag v-for="f in flags(row)" :key="f.text" size="small" :type="f.type" effect="plain">{{ f.text }}</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="所属需求" min-width="160" show-overflow-tooltip>
            <template #default="{ row }"><span :class="{ muted: !row.requirement_id }">{{ row.requirement_id ? row.requirement_name : '内部安排' }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="96">
            <template #default="{ row }"><span class="status" :style="{ background: STATUS[row.status]?.color }">{{ STATUS[row.status]?.name }}</span></template>
          </el-table-column>
          <el-table-column label="负责人" prop="owner_name" width="90" />
          <el-table-column label="测试人" width="90"><template #default="{ row }">{{ row.tester_name || '—' }}</template></el-table-column>
          <el-table-column label="优先级" width="80">
            <template #default="{ row }"><span class="dot" :style="{ background: PRIORITY[row.priority]?.color }" />{{ PRIORITY[row.priority]?.name }}</template>
          </el-table-column>
          <el-table-column label="截止" width="140">
            <template #default="{ row }"><span :class="{ late: row.overdue_days > 0 }">{{ full(row.due_time) }}</span></template>
          </el-table-column>
          <el-table-column label="用例" width="64" align="center" prop="case_count" />
          <el-table-column label="节点" width="70" align="center">
            <template #default="{ row }">{{ row.node_total ? row.node_done + '/' + row.node_total : '—' }}</template>
          </el-table-column>
          <el-table-column label="迭代" prop="sprint_name" width="120" show-overflow-tooltip />
        </el-table>
        <el-pagination
          v-if="rows.length > size"
          v-model:current-page="page"
          v-model:page-size="size"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          :total="rows.length"
          class="pager" />
        <p v-else class="delivery-muted">共 {{ rows.length }} 项</p>
      </el-tab-pane>
      <el-tab-pane label="全部用例" name="cases">
        <div class="delivery-tools filters">
          <el-select v-model="cq.sprintId" clearable placeholder="全部迭代" aria-label="迭代">
            <el-option v-for="s in opts.sprints" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
          <el-select v-model="cq.requirementId" clearable filterable placeholder="全部需求" aria-label="所属需求" style="width: 190px">
            <el-option label="内部安排（无需求）" value="INTERNAL" />
            <el-option v-for="r in opts.requirements" :key="r.id" :label="r.code + ' ' + r.name" :value="r.id" />
          </el-select>
          <el-select v-model="cq.result" clearable placeholder="最近结果" aria-label="最近测试结果">
            <el-option label="尚未测试" value="NONE" />
            <el-option v-for="(v, k) in RESULT" :key="k" :label="v[0]" :value="k" />
          </el-select>
          <el-input v-model="cq.keyword" clearable placeholder="搜索用例或任务" prefix-icon="Search" style="width: 200px" aria-label="搜索用例" />
          <span class="delivery-muted">用例只能在所属任务中修改。</span>
        </div>
        <el-table :data="pagedCases" v-loading="casesLoading" empty-text="没有测试用例">
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="case-detail">
                <p v-if="row.precondition"><b>前置条件：</b>{{ row.precondition }}</p>
                <ol><li v-for="(s, i) in row.steps" :key="i">{{ s }}</li></ol>
                <p><b>预期结果：</b>{{ row.expected }}</p>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="用例" prop="name" min-width="220">
            <template #default="{ row }">{{ row.name }}<el-tag v-if="row.added_in_test" size="small" effect="plain" style="margin-left: 6px">测试中补充</el-tag></template>
          </el-table-column>
          <el-table-column label="重要程度" width="88"><template #default="{ row }">{{ IMPORTANCE[row.importance] || '—' }}</template></el-table-column>
          <el-table-column label="所属任务" min-width="200">
            <template #default="{ row }"><el-button link type="primary" @click="open({ id: row.task_id })">{{ row.task_code }} {{ row.task_name }}</el-button></template>
          </el-table-column>
          <el-table-column label="需求" min-width="140" show-overflow-tooltip>
            <template #default="{ row }">{{ row.requirement_name || '内部安排' }}</template>
          </el-table-column>
          <el-table-column label="迭代" prop="sprint_name" width="120" show-overflow-tooltip />
          <el-table-column label="最近结果" width="96">
            <template #default="{ row }">
              <el-tag v-if="row.last_result" size="small" :type="RESULT[row.last_result]?.[1]">{{ RESULT[row.last_result]?.[0] }}</el-tag>
              <span v-else class="muted">尚未测试</span>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination v-if="shownCases.length > 50" v-model:current-page="cpage" :page-size="50" layout="total, prev, pager, next" :total="shownCases.length" class="pager" />
      </el-tab-pane>
    </el-tabs>
    <TaskForm v-model="creating" @saved="(t) => open(t)" />
  </Page>
</template>
<style scoped>
.filters { gap: 10px; }
.filters .el-select { width: 140px; }
.tname { font-weight: 500; }
.tflags { display: flex; gap: 4px; flex-wrap: wrap; margin-top: 3px; }
.tflags:empty { display: none; }
.status { color: #fff; font-size: 12px; padding: 2px 8px; border-radius: 10px; white-space: nowrap; }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 5px; }
.late { color: var(--el-color-danger); font-weight: 600; }
.muted { color: var(--el-text-color-secondary); }
.pager { margin-top: 14px; justify-content: flex-end; }
.case-detail { padding: 4px 50px; font-size: 13px; line-height: 1.8; }
:deep(.clickable) { cursor: pointer; }
</style>
