<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, codeLabel, full, useLive, useMe, ymd } from './core'
import { kinds } from './outputs'
import { provideCommits } from './github'
import { records, contributions } from './outputFeed'
import OutputLinks from './OutputLinks.vue'

const route = useRoute(), router = useRouter(), me = useMe()
const data = ref(null), loading = ref(true), error = ref(false)
const author = ref(''), type = ref(''), term = ref(''), sprint = ref(''), dates = ref(null), page = ref(1)
const mine = computed(() => route.query.mine === '1')
const commits = provideCommits(computed(() => data.value?.outputs || []))
const types = { REPORT: '测试报告', ...kinds }
const results = { PASS: '通过', FAIL: '未通过', BLOCKED: '受阻' }
const report = ref(null), details = ref(null), failed = ref(false)
let version = 0
async function load() {
  const seq = ++version
  try {
    const next = await api.get('/projects/' + route.params.projectId + '/output-feed')
    if (seq !== version) return
    data.value = next
    error.value = false
    if (report.value && !next.reports.some(r => r.id === report.value.id)) report.value = null
  } catch {
    if (seq !== version) return
    data.value = report.value = null
    error.value = true
  } finally {
    if (seq === version) loading.value = false
  }
}
load()
useLive(load)
const all = computed(() => data.value ? records(data.value) : [])
const sprints = computed(() => new Map(all.value.map(x => [x.sprint_id, x.sprint_name || '未排期'])))
const scoped = computed(() => {
  const kw = term.value.trim().toLowerCase()
  return all.value.filter(x => {
    if (route.query.task && x.issue_id !== route.query.task) return false
    if (type.value && x.type !== type.value) return false
    if (sprint.value && x.sprint_id !== sprint.value) return false
    if (dates.value?.length && (ymd(x.created_at) < dates.value[0] || ymd(x.created_at) > dates.value[1])) return false
    return !kw || [x.task_code, codeLabel(x.task_code), x.task_name, x.milestone_name, x.title, x.url, types[x.type],
      ...x.people.map(p => p.name), ...Object.values(commits.value[x.id]?.commit || {})].join(' ').toLowerCase().includes(kw)
  })
})
const people = computed(() => contributions(scoped.value))
const selected = computed(() => mine.value ? me.value.userId : author.value)
const filtered = computed(() => scoped.value.filter(x => !selected.value || x.people.some(p => p.id === selected.value)))
const visible = computed(() => filtered.value.slice((page.value - 1) * 30, page.value * 30))
watch([selected, term, dates, sprint, type, () => route.query.task], () => page.value = 1)
watch(filtered, rows => page.value = Math.min(page.value, Math.max(1, Math.ceil(rows.length / 30))))
function filterBy(id) {
  author.value = id === selected.value ? '' : id
  if (mine.value) router.replace({ query: { ...route.query, mine: undefined } })
}
function toggleMine() {
  author.value = ''
  router.replace({ query: { ...route.query, mine: mine.value ? undefined : '1' } })
}
function reset() {
  author.value = type.value = term.value = sprint.value = ''
  dates.value = null
  router.replace({ query: {} })
}
async function inspect(row) {
  report.value = row
  details.value = null
  failed.value = false
  try {
    const round = await api.get('/projects/' + route.params.projectId + '/output-feed/reports/' + row.id)
    if (report.value?.id !== row.id) return
    details.value = round.case_snapshot.map(c => ({ ...c, ...round.results.find(r => r.case_id === c.id) }))
  } catch {
    if (report.value?.id === row.id) failed.value = true
  }
}
</script>
<template>
  <section v-loading="loading" class="feed">
    <el-empty v-if="error" description="暂时无法读取成果"><el-button @click="load">重试</el-button></el-empty>
    <template v-else-if="data">
      <div class="filters">
        <el-button :type="mine ? 'primary' : 'default'" :aria-pressed="mine" @click="toggleMine">我的成果</el-button>
        <el-select v-model="type" clearable placeholder="全部成果类型" aria-label="成果类型">
          <el-option v-for="(name, key) in types" :key="key" :value="key" :label="name" />
        </el-select>
        <el-select v-model="sprint" clearable placeholder="全部迭代" aria-label="成果迭代">
          <el-option v-for="[id, name] in sprints" :key="id" :value="id" :label="name" />
        </el-select>
        <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
        <el-input v-model="term" clearable placeholder="任务、节点、提交说明或作者" />
        <el-button text @click="reset">重置</el-button>
      </div>
      <div class="members">
        <button :aria-pressed="!selected" @click="filterBy('')">全部成员 <b>{{ scoped.length }}</b></button>
        <button v-for="p in people" :key="p.id" :aria-pressed="selected === p.id" @click="filterBy(p.id)"
          :title="p.links + ' 项链接，' + p.reports + ' 份测试报告'">
          {{ p.name }} <b>{{ p.links + p.reports }}</b>
        </button>
      </div>
      <p class="note">共 {{ filtered.length }} 条 · 按登记或测试结论时间倒序
        <el-link v-if="route.query.task" type="primary" @click="reset">清除任务筛选</el-link>
      </p>
      <el-table :data="visible" row-key="key" empty-text="暂无符合条件的成果记录">
        <el-table-column label="时间" width="152"><template #default="{row}">{{ full(row.created_at) }}</template></el-table-column>
        <el-table-column label="完成人" min-width="100"><template #default="{row}">{{ row.people.map(p=>p.name).join('、') }}</template></el-table-column>
        <el-table-column label="成果内容" min-width="340">
          <template #default="{row}">
            <template v-if="row.type === 'REPORT'">
              <el-tag size="small" :type="row.conclusion === 'PASS' ? 'success' : 'danger'">测试{{ results[row.conclusion] }}</el-tag>
              <el-link type="primary" class="report-link" @click="inspect(row)">第 {{ row.round_no }} 轮测试报告</el-link>
              <div class="note">{{ row.passed }} / {{ row.total }} 用例通过 · {{ row.executed - row.passed - row.blocked }} 未通过 · {{ row.blocked }} 受阻</div>
            </template>
            <OutputLinks v-else :rows="[row]" hide-author />
          </template>
        </el-table-column>
        <el-table-column label="关联任务" min-width="220">
          <template #default="{row}">
            <span>{{ codeLabel(row.task_code) }} · {{ row.task_name }}</span>
            <div class="note">{{ row.sprint_name }} {{ row.milestone_name }}</div>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-if="filtered.length > 30" v-model:current-page="page" layout="prev, pager, next" :total="filtered.length" :page-size="30" />
    </template>
    <el-drawer :model-value="!!report" title="测试报告" size="min(640px, 96vw)" @close="report = null" append-to-body>
      <div v-if="report" class="test-report">
        <h3>{{ codeLabel(report.task_code) }} · {{ report.task_name }}</h3>
        <p>第 {{ report.round_no }} 轮 · 测试{{ results[report.conclusion] }} · {{ report.passed }} / {{ report.total }} 用例通过</p>
        <p class="note">{{ report.people.map(p=>p.name).join('、') }} · {{ full(report.created_at) }}</p>
        <el-button v-if="failed" @click="inspect(report)">重新读取用例</el-button>
        <el-skeleton v-else-if="!details" animated />
        <article v-for="(c, i) in details" :key="c.id">
          <el-tag :type="c.result === 'PASS' ? 'success' : 'danger'">{{ results[c.result] }}</el-tag>
          <strong>{{ i + 1 }}. {{ c.name }}</strong> <span class="note">{{ c.tester_name }}</span>
          <p v-if="c.precondition">前置条件 · {{ c.precondition }}</p>
          <ol><li v-for="(step, j) in c.steps" :key="j">{{ step }}</li></ol>
          <p>预期结果 · {{ c.expected }}</p>
          <p>实际结果 · {{ c.actual || (c.result === 'PASS' ? '与预期一致' : '未填写') }}</p>
        </article>
      </div>
    </el-drawer>
  </section>
</template>
<style scoped>
.feed { min-height: 200px }
.feed :deep(.el-tag--success), .test-report .el-tag--success { color: #247347; }
.feed :deep(.el-tag--danger), .test-report .el-tag--danger { color: #b83232; }
.filters, .members { display:flex; gap:10px; align-items:center }
.filters { flex-wrap:wrap }
.filters .el-select { width:156px }
.filters .el-input { flex:1 1 210px }
.filters :deep(.el-date-editor) { max-width:300px }
.members { margin-top:16px; overflow:auto; padding-bottom:4px }
.members button { background:var(--el-fill-color-light); color:var(--el-text-color-regular); border:1px solid transparent; border-radius:6px; padding:9px 12px; cursor:pointer; white-space:nowrap }
.members button:hover, .members button[aria-pressed=true] { color:var(--el-color-primary); border-color:var(--el-color-primary); background:var(--el-color-primary-light-9) }
.members b { margin-left:6px }
.report-link, .test-report strong { margin-left:8px }
.note { color:var(--el-text-color-secondary); font-size:13px; line-height:1.7 }
.test-report article { padding:16px 0; border-top:1px solid var(--el-border-color-lighter); overflow-wrap:anywhere; white-space:pre-wrap }
.test-report p { line-height:1.7 }
.el-pagination { margin-top:16px; justify-content:flex-end }
</style>
