<script setup>
// 任务列表（9.3）。
import { ref, reactive, computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Page from '@/delivery/Layout.vue'
import TaskForm from './TaskForm.vue'
import PersonSelect from './PersonSelect.vue'
import { api, useMe, useLive, loadOptions, STATUS, taskStatus, taskKind, isGeneral, plain, PRIORITY, flags, day, full } from './core'
const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const me = useMe()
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
useLive(load)
const mode = ref('ALL')
const selected = computed(() => mode.value === 'ALL' ? rows.value : rows.value.filter(t => t.task_mode === mode.value))
watch(mode, () => {
  page.value = 1
  if (mode.value === 'GENERAL') {
    q.requirementId = ''
    q.status = q.status.filter(x => ['TODO','DEV','ARCHIVED','CANCELLED'].includes(x))
    if (q.flag === 'noCase') q.flag = ''
  }
})
const paged = computed(() => selected.value.slice((page.value - 1) * size.value, page.value * size.value))
const testing = computed(() => me.value.menus.includes('cases'))
const STATUS_OPTIONS = computed(() => !testing.value || mode.value === 'GENERAL' ? ['TODO','DEV','ARCHIVED','CANCELLED'] : ['TODO', 'DEV', 'WAIT_TEST', 'TESTING', 'WAIT_ARCHIVE', 'ARCHIVED', 'CANCELLED'])
const FLAGS = { overdue: '已延期', dueSoon: '即将到期', blocked: '阻塞中', stale: '停滞（多日无进展）', noCase: '还没有测试用例', risk: '任一风险' }
const visibleFlags = computed(() => Object.fromEntries(Object.entries(FLAGS).filter(([k]) => testing.value || k !== 'noCase')))
function open(t) {
  router.replace({ query: { ...route.query, task: t.id } })
}
function reset() {
  mode.value = 'ALL'
  Object.assign(q, { sprintId: '', status: [], ownerId: null, teamId: '', requirementId: '', flag: '', mine: false, keyword: '' })
}
const creating = ref(false)
const canCreate = computed(() => me.value.can?.createTask)

</script>
<template>
  <Page title="任务" caption="集中查看日常事务与需求开发，点击任务查看进展和附件。">
    <template #actions>
      <el-button v-if="canCreate" type="primary" icon="Plus" @click="creating = true">新建任务</el-button>
    </template>
    <div class="delivery-tools filters">
      <el-radio-group v-model="mode" aria-label="任务类型">
        <el-radio-button value="ALL">全部</el-radio-button>
        <el-radio-button value="GENERAL">事务任务</el-radio-button>
        <el-radio-button value="DEVELOPMENT">开发任务</el-radio-button>
      </el-radio-group>
      <el-select v-if="opts.sprints.length" v-model="q.sprintId" clearable placeholder="全部迭代" aria-label="迭代">
        <el-option v-for="s in opts.sprints" :key="s.id" :label="s.name" :value="s.id" />
      </el-select>
      <el-select v-model="q.status" multiple collapse-tags clearable placeholder="全部状态" aria-label="状态" style="width: 190px">
        <el-option v-for="s in STATUS_OPTIONS" :key="s" :label="s==='ARCHIVED' && (!testing || mode!=='DEVELOPMENT') ? '已完成' : STATUS[s].name" :value="s" />
      </el-select>
      <div style="width: 150px"><PersonSelect v-model="q.ownerId" clearable placeholder="全部负责人" /></div>
      <el-select v-if="opts.teams.length" v-model="q.teamId" clearable placeholder="全部小组" aria-label="小组">
        <el-option v-for="t in opts.teams" :key="t.id" :label="t.name" :value="t.id" />
      </el-select>
      <el-select v-if="mode!=='GENERAL' && me.menus.includes('requirements')" v-model="q.requirementId" clearable filterable placeholder="全部需求" aria-label="所属需求" style="width: 190px">
        <el-option label="无需求关联" value="INTERNAL" />
        <el-option v-for="r in opts.requirements" :key="r.id" :label="r.code + ' ' + r.name" :value="r.id" />
      </el-select>
      <el-select v-model="q.flag" clearable placeholder="风险标记" aria-label="风险标记">
        <el-option v-for="(n, k) in visibleFlags" :key="k" :label="n" :value="k" :disabled="mode==='GENERAL' && k==='noCase'" />
      </el-select>
      <el-input v-model="q.keyword" clearable placeholder="搜索编号或名称" prefix-icon="Search" style="width: 190px" aria-label="搜索任务" />
      <el-checkbox v-model="q.mine">只看与我相关</el-checkbox>
      <el-button link @click="reset">清空筛选</el-button>
    </div>
    <el-table :data="paged" v-loading="loading" row-class-name="clickable" @row-click="open" empty-text="没有符合条件的任务">
      <el-table-column label="编号" prop="code" width="86" />
      <el-table-column label="任务" min-width="225">
        <template #default="{ row }">
          <div class="tname"><span class="type-pill" :class="{ general: isGeneral(row) }">{{ taskKind(row) }}</span>{{ row.name }}</div>
          <div v-if="row.description_preview" class="note">{{ isGeneral(row) ? row.description_preview : plain(row.description_preview) }}</div>
          <div class="tflags">
            <el-tag v-for="f in flags(row)" :key="f.text" size="small" :type="f.type" effect="plain">{{ f.text }}</el-tag>
          </div>
        </template>
      </el-table-column>
      <el-table-column v-if="mode!=='GENERAL' && me.menus.includes('requirements')" label="所属需求" min-width="160" show-overflow-tooltip>
        <template #default="{ row }"><span :class="{ muted: !row.requirement_id }">{{ row.requirement_id ? row.requirement_name : isGeneral(row) ? '—' : '内部开发' }}</span></template>
      </el-table-column>
      <el-table-column label="状态" width="96">
        <template #default="{ row }"><span class="status" :style="{ background: STATUS[row.status]?.color }">{{ taskStatus(row) }}</span></template>
      </el-table-column>
      <el-table-column label="负责人" prop="owner_name" width="90" />
      <el-table-column v-if="testing && mode!=='GENERAL'" label="测试人" width="90"><template #default="{ row }">{{ row.tester_name || '—' }}</template></el-table-column>
      <el-table-column label="优先级" width="80">
        <template #default="{ row }"><span class="dot" :style="{ background: PRIORITY[row.priority]?.color }" />{{ PRIORITY[row.priority]?.name }}</template>
      </el-table-column>
      <el-table-column label="截止" width="140">
        <template #default="{ row }"><span :class="{ late: row.overdue_days > 0 }">{{ row.due_time ? full(row.due_time) : '不限期' }}</span></template>
      </el-table-column>
      <el-table-column v-if="testing && mode!=='GENERAL'" label="用例" width="64" align="center"><template #default="{row}">{{ isGeneral(row) ? '—' : row.case_count }}</template></el-table-column>
      <el-table-column v-if="mode!=='GENERAL'" label="节点" width="70" align="center">
        <template #default="{ row }">{{ row.node_total ? row.node_done + '/' + row.node_total : '—' }}</template>
      </el-table-column>
      <el-table-column label="迭代" prop="sprint_name" width="120" show-overflow-tooltip />
    </el-table>
    <el-pagination
      v-if="selected.length > size"
      v-model:current-page="page"
      v-model:page-size="size"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next"
      :total="selected.length"
      class="pager" />
    <p v-else class="delivery-muted">共 {{ selected.length }} 项</p>
    <TaskForm v-model="creating" :initial-mode="mode==='ALL' ? (q.sprintId || q.requirementId && q.requirementId!=='INTERNAL' ? 'DEVELOPMENT':'GENERAL') : mode" :sprint-id="q.sprintId === 'ALL' ? '' : q.sprintId" @saved="t => { if(mode!=='ALL' || isGeneral(t) && (q.requirementId || q.sprintId)) mode=t.task_mode; open(t) }" />
  </Page>
</template>
<style scoped>
.type-pill {display:inline-block;vertical-align:1px;padding:1px 7px;margin-right:7px;font-size:11px;font-weight:500;border-radius:5px;color:var(--el-color-primary);background:var(--el-color-primary-light-9)}
.type-pill.general {background:light-dark(#f2edff,#40345d);color:light-dark(#7354b8,#cdbbfe)}

.filters { gap: 10px; }
.filters .el-select { width: 140px; }
.tname {font-weight:600}
.note {font-size:13px;color:var(--muted);text-overflow:ellipsis;white-space:nowrap;overflow:hidden;margin-top:3px}
.tflags { display: flex; gap: 4px; flex-wrap: wrap; margin-top: 3px; }
.tflags:empty { display: none; }
.status { color: #fff; font-size: 12px; padding: 2px 8px; border-radius: 10px; white-space: nowrap; }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 5px; }
.late { color: var(--el-color-danger); font-weight: 600; }
.muted { color: var(--el-text-color-secondary); }
.pager { margin-top: 14px; justify-content: flex-end; }
:deep(.clickable) { cursor: pointer; }
</style>
