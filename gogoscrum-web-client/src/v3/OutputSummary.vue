<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, codeLabel, full, useLive, useMe, ymd, loadPeople, loadMe } from './core'
import { kinds, githubKind } from './outputs'
import { taskReport, memberReport, columns, testLabel } from './outputReport'
import GitHubRepositories from './GitHubRepositories.vue'
import { provideCommits } from './github'
import Page from '@/delivery/Layout.vue'
import OutputLinks from './OutputLinks.vue'
const route = useRoute(),
  router = useRouter(),
  project = route.params.projectId
const me = useMe(),
  data = ref(null),
  roster = ref([]),
  loading = ref(true),
  unavailable = ref(false)
const group = ref('task'),
  sprint = ref(''),
  mine = ref(false),
  team = ref(false),
  focus = ref(''),
  drill = ref(null)
const author = ref(''),
  type = ref(''),
  keyword = ref(''),
  dates = ref(null),
  page = ref(1)
const commits = provideCommits(computed(() => data.value?.outputs || []))
const lead = computed(() => me.value.roles.includes('LEAD'))
const manager = computed(() => lead.value || me.value.can.manageSettings)
let version = 0
async function load() {
  const request = ++version
  try {
    const who = await loadMe(project, true)
    if (request !== version) return
    if (!who.menus.includes('outputs')) {
      data.value = null
      return router.replace('/projects/' + project + '/board')
    }
    const [report, people] = await Promise.all([
      api.get('/projects/' + project + '/output-summary'),
      loadPeople(project, true)
    ])
    if (request !== version) return
    if (!data.value) sprint.value = report.currentSprintId || ''
    data.value = report
    roster.value = people
    unavailable.value = false
    if (!lead.value) team.value = false
    if (!manager.value) focus.value = ''
  } catch {
    if (request === version) {
      data.value = null
      roster.value = []
      unavailable.value = true
    }
  } finally {
    if (request === version) loading.value = false
  }
}
load()
useLive(load)
const tasks = computed(() => (data.value ? taskReport(data.value) : []))
const current = computed(() => tasks.value.find((t) => t.id === route.query.task))
const authors = computed(() => [
  ...new Map((data.value?.outputs || []).map((o) => [o.author_id, o.author_name])).entries()
])
const scoped = computed(() =>
  tasks.value.filter((t) => {
    if (sprint.value && (t.sprint_id || 'BACKLOG') !== sprint.value) return false
    if (mine.value && !t.people.has(me.value.userId)) return false
    if (team.value && !me.value.leadTeams.includes(t.team_id)) return false
    const term = keyword.value.trim().toLowerCase()
    const match = (values) => values.join(' ').toLowerCase().includes(term)
    const taskMatch = match([
      t.code,
      codeLabel(t.code),
      t.name,
      t.owner_name,
      ...t.history.flatMap((r) => [r.tester_name, ...r.people.map((p) => p.tester_name)])
    ])
    if (!author.value && !type.value && !dates.value?.length && taskMatch) return true
    return t.items.some(
      (o) =>
        (!author.value || o.author_id === author.value) &&
        (!type.value || (githubKind(o.url) || o.kind) === type.value) &&
        (!dates.value?.length || (ymd(o.created_at) >= dates.value[0] && ymd(o.created_at) <= dates.value[1])) &&
        (taskMatch ||
          match([o.title, o.url, o.author_name, o.milestone_name, ...Object.values(commits.value[o.id]?.commit || {})]))
    )
  })
)
const tiles = computed(() => [
  ['', '全部任务', scoped.value.length],
  ['linked', '本轮已关联', scoped.value.filter((t) => t.latest?.items.length).length],
  ['passed', '测试通过', scoped.value.filter((t) => t.latest?.conclusion === 'PASS').length],
  ['tested', '已出结论轮次', scoped.value.reduce((n, t) => n + t.history.filter((r) => r.conclusion).length, 0)]
])
const alerts = [
  ['missing', '本轮待补充'],
  ['failed', '测试退回'],
  ['retest', '待复测']
]
const filtered = computed(() =>
  scoped.value.filter((t) => {
    if (focus.value === 'linked') return t.latest?.items.length
    if (focus.value === 'passed') return t.latest?.conclusion === 'PASS'
    if (focus.value === 'tested') return t.history.some((r) => r.conclusion)
    return !focus.value || t[focus.value]
  })
)
const members = computed(() =>
  memberReport(filtered.value, roster.value).filter(
    (row) =>
      (!mine.value || row.id === me.value.userId) &&
      (Object.keys(row.drill).length ||
        !(focus.value || team.value || author.value || type.value || dates.value?.length || keyword.value.trim()))
  )
)
const list = computed(() => {
  if (!drill.value) return filtered.value
  const { id, key } = drill.value
  const ids = members.value.find((m) => m.id === id)?.drill[key]
  return filtered.value.filter((t) => ids?.has(t.id))
})
const results = computed(() => (group.value === 'task' ? list.value : members.value))
const visible = computed(() => results.value.slice((page.value - 1) * 30, page.value * 30))
watch([sprint, mine, team, focus, author, type, keyword, dates], () => {
  drill.value = null
  page.value = 1
})
watch(group, () => {
  page.value = 1
  if (group.value === 'member') drill.value = null
})
watch(
  () => results.value.length,
  (n) => {
    page.value = Math.min(page.value, Math.max(1, Math.ceil(n / 30)))
  }
)
function inspect(row, key, label) {
  group.value = 'task'
  drill.value = { id: row.id, name: row.name, key, label }
}
function open(id) {
  const query = { ...route.query, task: id || undefined }
  if (id) router.push({ query })
  else router.replace({ query })
}
function reset() {
  sprint.value = data.value.currentSprintId || ''
  focus.value = keyword.value = author.value = type.value = ''
  mine.value = team.value = false
  dates.value = drill.value = null
  page.value = 1
}
</script>
<template>
  <Page title="成果汇总" caption="按任务核对交付与测试，按成员查看实际贡献。此页仅供查看。">
    <template #actions>
      <el-button icon="Connection" @click="router.push({name:'GitHubInbox'})">GitHub 提交</el-button>
      <GitHubRepositories v-if="me.can.manageSettings" />
    </template>
    <el-empty v-if="unavailable" description="暂时无法读取项目成果"
      ><el-button @click="load">重新加载</el-button></el-empty
    >
    <div v-else-if="data" class="report">
      <div class="delivery-tools">
        <el-radio-group v-model="group" aria-label="分组">
          <el-radio-button value="task">按任务</el-radio-button>
          <el-radio-button value="member">按成员</el-radio-button>
        </el-radio-group>
        <el-select v-model="sprint" aria-label="成果迭代" class="sprint">
          <el-option label="全部迭代" value="" />
          <el-option
            v-for="s in data.sprints"
            :key="s.id"
            :label="s.name + (s.id === data.currentSprintId ? ' · 当前' : '')"
            :value="s.id" />
          <el-option label="未排期" value="BACKLOG" />
        </el-select>
        <el-checkbox v-model="mine">只看我的</el-checkbox>
        <el-checkbox v-if="lead" v-model="team">只看本组</el-checkbox>
        <el-input v-model="keyword" clearable placeholder="任务、节点、提交说明或作者" />
        <el-button text @click="reset">重置</el-button>
      </div>
      <div class="tiles">
        <button
          v-for="[key, label, n] in tiles"
          :key="key"
          :aria-pressed="focus === key"
          @click="focus = focus === key ? '' : key">
          {{ label }}<strong>{{ n }}</strong>
        </button>
      </div>
      <div class="delivery-tools">
        <el-select v-model="author" clearable filterable placeholder="全部完成人" aria-label="完成人">
          <el-option v-for="[id, name] in authors" :key="id" :label="name" :value="id" />
        </el-select>
        <el-select v-model="type" clearable placeholder="全部成果类型" aria-label="成果类型">
          <el-option v-for="(name, id) in kinds" :key="id" :label="name" :value="id" />
        </el-select>
        <el-date-picker
          v-model="dates"
          type="daterange"
          start-placeholder="登记起始日"
          end-placeholder="登记结束日"
          value-format="YYYY-MM-DD" />
        <template v-if="manager">
          <el-button
            v-for="[key, label] in alerts"
            :key="key"
            :type="focus === key ? 'primary' : 'default'"
            size="small"
            round
            @click="focus = focus === key ? '' : key"
            >{{ label }} {{ scoped.filter((t) => t[key]).length }}</el-button
          >
        </template>
      </div>
      <p v-if="author || type || dates?.length">筛选匹配的任务，保留任务的全部交付记录与测试轮次。</p>
      <template v-if="group === 'member'">
        <p>前四列按负责人统计。本人交付按登记人和任务去重，测试按实际执行人统计。同一轮可有多人参与。</p>
        <p>待补充仅统计尚未得出结论且未关联成果的提测。点击数字查看对应任务。</p>
        <el-table :data="visible" row-key="id" empty-text="暂无匹配成员">
          <el-table-column prop="name" label="成员" fixed min-width="125" />
          <el-table-column
            v-for="[key, label] in columns"
            :key="key"
            :label="label"
            align="center"
            :min-width="Math.max(96, label.length * 16 + 24)">
            <template #default="{ row }">
              <el-link v-if="row.metrics[key]" type="primary" @click="inspect(row, key, label)">{{
                row.metrics[key]
              }}</el-link>
              <span v-else class="muted">0</span>
            </template>
          </el-table-column>
        </el-table>
      </template>
      <template v-else>
        <p>
          <el-link v-if="drill" type="primary" @click="group = 'member'">‹ 返回成员列表</el-link>
          {{ drill ? drill.name + ' · ' + drill.label + ' · ' : '' }}共 {{ list.length }} 项任务 ·
          点击任务查看本轮交付和历次测试
        </p>
        <el-table :data="visible" row-key="id" empty-text="暂无符合条件的任务">
          <el-table-column label="任务 / 负责人" min-width="210">
            <template #default="{ row }">
              <el-link type="primary" @click="open(row.id)">{{ codeLabel(row.code) }} · {{ row.name }}</el-link>
              <div class="muted">
                {{ row.owner_name || '未指定' }} · {{ row.sprint_id ? row.sprint_name : '未排期' }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="交付状态" width="143">
            <template #default="{ row }">
              <el-tag :type="row.missing ? 'warning' : row.latest?.items.length ? 'success' : 'info'" effect="light">{{
                row.record
              }}</el-tag>
              <div v-if="row.items.length" class="muted">
                {{ row.items.length }} 项 · 最近登记<br />{{ full(row.items[0].created_at) }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="最近成果 / 完成人" min-width="255">
            <template #default="{ row }">
              <OutputLinks v-if="row.items.length" :rows="row.items.slice(0, 1)" />
              <span v-else class="muted">暂无登记</span>
              <div v-if="row.extra" class="warning">{{ row.extra }} 项未纳入测试</div>
            </template>
          </el-table-column>
          <el-table-column label="最近测试" min-width="154">
            <template #default="{ row }">
              <b :class="{ warning: row.failed, pass: row.latest?.conclusion === 'PASS' }"
                >{{ row.retest ? '复测 · ' : '' }}{{ testLabel(row.latest) }}</b
              >
              <div v-if="row.latest" class="muted">
                第 {{ row.latest.round_no }} 轮 · {{ row.latest.tester_name }}<br />{{ row.latest.passed }} /
                {{ row.latest.total }} 用例通过
              </div>
            </template>
          </el-table-column>
        </el-table>
      </template>
      <el-pagination
        v-if="results.length > 30"
        v-model:current-page="page"
        layout="prev, pager, next"
        :total="results.length"
        :page-size="30" />

      <el-drawer
        class="output-inspector"
        :model-value="!!current"
        @close="open()"
        size="min(680px, 100%)"
        title="成果详情 · 只读">
        <template v-if="current">
          <h3>{{ codeLabel(current.code) }} · {{ current.name }}</h3>
          <p>负责人 {{ current.owner_name || '未指定' }} · {{ current.record }}</p>
          <h4>交付记录（{{ current.items.length }}）</h4>
          <OutputLinks v-if="current.items.length" :rows="current.items" details />
          <p v-else>暂无登记</p>
          <h4>测试记录（{{ current.history.length }}）</h4>
          <p v-if="!current.history.length">尚未提测</p>
          <section v-for="r in current.history" :key="r.id" class="round">
            <strong>第 {{ r.round_no }} 轮 · {{ testLabel(r) }}</strong>
            <p>
              指派给 {{ r.tester_name }} ·
              {{ r.concluded_at ? '结论时间 ' + full(r.concluded_at) : '提测时间 ' + full(r.created_at) }}
            </p>
            <div>
              用例 {{ r.total }} · 已执行 {{ r.executed }} · 通过 {{ r.passed }} · 未通过
              {{ r.executed - r.passed - r.blocked }} · 受阻 {{ r.blocked }}
            </div>
            <p v-for="person in r.people" :key="person.tester_id">
              {{ person.tester_name }} 执行 {{ person.executed }} 条 · 通过 {{ person.passed }} 条
            </p>
            <OutputLinks v-if="r.items.length" :rows="r.items" />
            <p v-else>本轮未记录关联成果</p>
          </section>
        </template>
      </el-drawer>
    </div>
    <el-skeleton v-else-if="loading" animated />
  </Page>
</template>
<style scoped>
.report .delivery-tools {
  justify-content: flex-start;
  gap: 10px;
}
.report .sprint {
  width: 210px;
}
.report .el-input {
  flex: 1 1 220px;
}
.report :deep(.el-date-editor) {
  flex: 0 1 260px;
  max-width: 100%;
}
.tiles {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin: 20px 0;
}
.tiles button {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);
  padding: 14px 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--el-text-color-regular);
  cursor: pointer;
  font-size: 14px;
}
.tiles button:hover,
.tiles button[aria-pressed='true'] {
  color: var(--el-color-primary);
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
}
.tiles strong {
  font-size: 24px;
  font-variant-numeric: tabular-nums;
}
.muted,
.report p {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.7;
}
.report p {
  margin: 16px 0 10px;
}
.round {
  padding: 16px;
  background: var(--el-fill-color-extra-light);
  margin-bottom: 12px;
  border-radius: 8px;
  line-height: 1.7;
}
.warning {
  color: var(--el-color-warning-dark-2);
}
.pass {
  color: var(--el-color-success-dark-2);
}
h4 {
  border-top: 1px solid var(--el-border-color-lighter);
  padding-top: 20px;
}
.el-pagination {
  margin-top: 16px;
}
@media (max-width: 900px) {
  .tiles {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .tiles button {
    padding: 10px;
    font-size: 13px;
  }
  .report .el-select {
    max-width: 100%;
  }
}
</style>
