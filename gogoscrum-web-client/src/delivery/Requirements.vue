<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { issueApi } from '@/api/issue'
import { projectApi } from '@/api/project'
import IssueEdit from '@/components/issue/IssueEdit.vue'
import Layout from './Layout.vue'
import { useTeam, can, get, post, user, fmt, projectPath } from './shared'
const { p, me, members, member } = useTeam()
const route = useRoute(),
  mine = ref(route.path.endsWith('/accept')),
  filters = ref(!!route.query.source)
const states = { UNPLANNED: '未排期', ACTIVE: '进行中', PENDING: '待验收', ACCEPTED: '已验收' }
const colors = { UNPLANNED: 'info', ACTIVE: 'primary', PENDING: 'warning', ACCEPTED: 'success' }
const priorities = { CRITICAL: '紧急', MAJOR: '高', NORMAL: '普通', LOW: '低', TRIVIAL: '低' }
const sources = ['内部需求', '客户反馈', '产品规划', '其他']
const rows = ref([]),
  sprints = ref([]),
  tab = ref(mine.value ? 'PENDING' : route.query.status || 'ALL'),
  source = ref(route.query.source || ''),
  key = ref(''),
  priority = ref(),
  sprint = ref()
const card = ref(),
  draft = ref(),
  plan = ref(),
  verdict = ref(),
  busy = ref(false),
  task = ref(),
  detail = ref({ items: [], history: [] })
const structuredCopy = (i) => JSON.parse(JSON.stringify(i))
const extraTask = computed(() => !!card.value && card.value.requirementStatus !== 'UNPLANNED')
const levels = { CRITICAL: '紧急', MAJOR: '高', NORMAL: '普通', LOW: '低' }
const writable = computed(() => can(me.value))
const visible = computed(() =>
  rows.value.filter(
    (i) =>
      (tab.value !== 'PENDING' || !mine.value || i.acceptor_id == user()) &&
      (tab.value === 'ALL' || tab.value === i.requirement_status) &&
      (!priority.value || (i.priority === 'TRIVIAL' ? 'LOW' : i.priority) === priority.value) &&
      (!source.value || i.source === source.value) &&
      (!sprint.value || i.sprint_id === sprint.value) &&
      (i.code + ' ' + i.name).toLowerCase().includes(key.value.toLowerCase())
  )
)
const url = (id) => '/api/issues/' + id
const load = async () => (rows.value = (await get(projectPath(p) + '/requirements')).data)
let timer,
  disposed = false
onMounted(async () => {
  sprints.value = (await projectApi.getById(p)).data.sprints.filter((s) => !s.backlog)
  await load()
  if (route.query.id) await view(route.query.id)
  if (disposed) return
  timer = setInterval(() => {
    if (!document.hidden && !draft.value && !plan.value && !verdict.value) load()
  }, 15000)
})
onBeforeUnmount(() => {
  disposed = true
  clearInterval(timer)
})
async function view(id) {
  const [a, b] = await Promise.all([issueApi.getById(id), get(url(id) + '/children')])
  if (a.data.projectId !== p || a.data.type !== 'REQUIREMENT') return
  detail.value = b.data
  card.value = a.data
}
function arrange() {
  const i = card.value
  plan.value = {
    revision: i.revision,
    sprintId: i.sprint?.backlog ? undefined : i.sprint?.id,
    criteria: i.criteria || '',
    acceptorId: i.acceptorId || user(),
    tasks: [{ name: extraTask.value ? '' : i.name }]
  }
}
async function commit(kind) {
  if (busy.value) return
  busy.value = true
  try {
    if (kind === 'edit') {
      let a = draft.value
      if (!a.name?.trim()) return ElMessage.warning('请填写需求名称')
      await (a.id ? issueApi.update(a) : issueApi.create(a))
      if (!a.id) {
        tab.value = 'UNPLANNED'
        key.value = ''
        priority.value = source.value = sprint.value = undefined
      }
      draft.value = null
    } else {
      const a = kind === 'plan' ? plan.value : verdict.value
      if (kind === 'plan' && (!a.tasks.length || a.tasks.some((t) => !t.name.trim())))
        return ElMessage.warning('请至少添加一条任务，并填写每一行标题')
      const payload =
        kind === 'plan' && extraTask.value ? { revision: a.revision, sprintId: a.sprintId, tasks: a.tasks } : a
      await post(url(card.value.id) + '/' + kind, payload)
      plan.value = verdict.value = null
    }
    ElMessage.success('已保存')
    if (card.value) await view(card.value.id)
    await load()
  } finally {
    busy.value = false
  }
}
function decide(passed) {
  verdict.value = { passed, revision: card.value.revision, returnedIds: [], note: '' }
}
async function taskClosed() {
  task.value = null
  if (card.value) await view(card.value.id)
  await load()
}
</script>
<template>
  <Layout title="需求列表" caption="写下目标，安排迭代后按任务进度验收。">
    <template #actions
      ><el-button icon="Refresh" @click="load">刷新</el-button
      ><el-button
        v-if="writable"
        type="primary"
        icon="Plus"
        @click="draft = { type: 'REQUIREMENT', projectId: p, priority: 'NORMAL', source: '内部需求' }"
        >新建需求</el-button
      ></template
    >
    <el-tabs v-model="tab"
      ><el-tab-pane name="ALL" label="全部" /><el-tab-pane v-for="(v, k) in states" :key="k" :name="k" :label="v"
    /></el-tabs>
    <div class="delivery-tools">
      <el-input v-model="key" style="width: 220px" clearable prefix-icon="Search" placeholder="搜索名称或编号" />
      <el-checkbox v-if="tab === 'PENDING'" v-model="mine">只看分给我的</el-checkbox>
      <el-button icon="Filter" @click="filters = !filters">{{ filters ? '收起筛选' : '筛选' }}</el-button>
      <el-button v-if="source || priority || sprint || key" link @click="source = priority = sprint = key = ''"
        >清除筛选</el-button
      >
      <template v-if="filters">
        <el-select v-model="source" clearable placeholder="全部来源"
          ><el-option v-for="s in sources" :key="s" :value="s"
        /></el-select>
        <el-select v-model="priority" clearable placeholder="全部优先级"
          ><el-option v-for="(v, k) in levels" :key="k" :value="k" :label="v"
        /></el-select>
        <el-select v-model="sprint" clearable placeholder="全部迭代"
          ><el-option v-for="s in sprints" :key="s.id" :value="s.id" :label="s.name"
        /></el-select>
      </template>
    </div>
    <el-table :data="visible" @row-click="(i) => view(i.id)" empty-text="没有符合条件的需求" style="cursor: pointer">
      <el-table-column label="需求名称" min-width="235"
        ><template #default="{ row }"
          ><el-link type="primary">{{ row.name }}</el-link>
          <div class="delivery-muted">
            {{ row.code }}
            <el-tag
              size="small"
              type="warning"
              v-if="row.requirement_status === 'UNPLANNED' && Number(row.needs_cleanup) === 1"
              >待整理</el-tag
            >
            ·
            {{ row.source || '来源未填' }}
          </div></template
        ></el-table-column
      >
      <el-table-column label="优先级" width="95"
        ><template #default="{ row }">{{ priorities[row.priority] }}</template></el-table-column
      >
      <el-table-column label="目标迭代" min-width="122"
        ><template #default="{ row }">{{ row.backlog ? '未安排' : row.sprint_name }}</template></el-table-column
      >
      <el-table-column label="任务进度" width="146"
        ><template #default="{ row }"
          ><template v-if="+row.total"
            >{{ row.done }} / {{ row.total
            }}<el-progress :show-text="false" :percentage="Math.round((row.done * 100) / row.total)" /></template
          ><span v-else class="delivery-muted">{{
            row.requirement_status === 'ACCEPTED' ? '历史需求' : '尚未拆分'
          }}</span></template
        ></el-table-column
      >
      <el-table-column label="验收人" width="108"
        ><template #default="{ row }">{{ member(row.acceptor_id) }}</template></el-table-column
      >
      <el-table-column label="状态" width="104"
        ><template #default="{ row }"
          ><el-tag :type="colors[row.requirement_status]">{{ states[row.requirement_status] }}</el-tag></template
        ></el-table-column
      >
    </el-table>
  </Layout>
  <el-drawer
    v-if="card"
    :model-value="true"
    @close="card = null"
    :title="card.code + ' · ' + card.name"
    class="delivery-drawer"
    size="min(680px,96vw)">
    <div class="delivery-tools">
      <el-tag :type="colors[card.requirementStatus]">{{ states[card.requirementStatus] }}</el-tag>
      <el-button v-if="writable" @click="draft = structuredCopy(card)">编辑需求</el-button>
      <el-button v-if="writable" :type="extraTask ? 'default' : 'primary'" @click="arrange">{{
        extraTask ? '添加任务' : '安排迭代'
      }}</el-button>
      <el-button icon="Refresh" @click="view(card.id)">刷新</el-button>
    </div>
    <p class="pre">{{ card.description || '暂无需求说明' }}</p>
    <section class="delivery-card">
      <h3>验收条件</h3>
      <p class="pre">{{ card.criteria || '排期时填写' }}</p>
      <div class="delivery-muted">
        验收人　{{ member(card.acceptorId) }}　·　{{ card.sprint?.backlog ? '未排期' : card.sprint?.name }}
      </div>
    </section>
    <el-alert v-if="detail.blocking?.length" title="以下阻断缺陷尚未解决，暂不能验收" type="warning" :closable="false">
      <el-link v-for="b in detail.blocking" :key="b.id" @click="task = b">{{ b.name }}</el-link></el-alert
    >
    <h3>归属任务与缺陷　{{ detail.items.filter((i) => i.completed_time).length }} / {{ detail.items.length }}</h3>
    <el-table :data="detail.items" empty-text="尚未拆分" @row-click="(i) => (task = i)" style="cursor: pointer"
      ><el-table-column label="名称" min-width="140"
        ><template #default="{ row }"
          ><el-link type="primary">{{ row.name }}</el-link></template
        ></el-table-column
      ><el-table-column label="迭代" prop="sprint_name" /><el-table-column
        label="负责人"
        prop="nickname" /><el-table-column label="进度" prop="label"
    /></el-table>
    <div style="margin-top: 24px" v-if="card.requirementStatus === 'PENDING' && writable">
      <el-button type="primary" @click="decide(true)">验收通过</el-button
      ><el-button @click="decide(false)">退回部分任务</el-button>
    </div>
    <p v-if="detail.versions?.length">
      关联版本　
      <router-link
        v-for="v in detail.versions"
        :key="v.id"
        :to="{ path: '/projects/' + p + '/releases', query: { id: v.id } }"
        >{{ v.version_no }}　</router-link
      >
    </p>
    <h3 style="margin-top: 28px">验收记录</h3>
    <p v-for="a in detail.history" :key="a.id">
      {{ fmt(a.created_at) }} · {{ a.nickname }} · {{ a.passed ? '通过' : '退回' }}　{{ a.note }}
    </p>
    <IssueEdit v-if="task" :projectId="p" :editIssueId="task.id" @issueFormClosed="taskClosed" />
  </el-drawer>
  <el-dialog
    v-if="draft"
    :model-value="true"
    :title="draft.id ? '编辑需求' : '新建需求'"
    width="min(550px,94vw)"
    @close="draft = null"
    append-to-body>
    <el-form label-position="top">
      <el-form-item label="需求名称" required
        ><el-input v-model="draft.name" maxlength="500" placeholder="填写需求名称"
      /></el-form-item>
      <el-form-item label="需求说明"><el-input type="textarea" :rows="4" v-model="draft.description" /></el-form-item>
      <details :open="!!draft.id" style="margin-bottom: 12px">
        <summary class="fold-label">更多信息</summary>
        <div class="delivery-grid">
          <el-form-item label="优先级"
            ><el-select v-model="draft.priority"
              ><el-option
                v-for="(v, k) in levels"
                :key="k"
                :label="v"
                :value="k === 'LOW' && draft?.priority === 'TRIVIAL' ? 'TRIVIAL' : k" /></el-select
          ></el-form-item>
          <el-form-item label="需求来源"
            ><el-select v-model="draft.source"><el-option v-for="s in sources" :key="s" :value="s" /></el-select
          ></el-form-item>
        </div>
      </details>
      <el-alert
        v-if="draft.requirementStatus === 'ACCEPTED'"
        type="warning"
        :closable="false"
        title="修改业务范围或验收条件后，需求需要重新验收，未上线版本需要重新确认范围。" />
      <template v-if="draft.id && draft.requirementStatus !== 'UNPLANNED'"
        ><el-form-item label="验收条件"><el-input type="textarea" v-model="draft.criteria" /></el-form-item>
        <el-form-item label="验收人"
          ><el-select v-model="draft.acceptorId"
            ><el-option
              v-for="m in members.filter(can)"
              :key="m.id"
              :value="m.user_id"
              :label="m.nickname" /></el-select></el-form-item
      ></template>
    </el-form>
    <template #footer
      ><el-button @click="draft = null">取消</el-button
      ><el-button type="primary" :loading="busy" @click="commit('edit')">保存需求</el-button></template
    ></el-dialog
  >
  <el-dialog
    v-if="plan"
    :model-value="true"
    :title="extraTask ? '添加任务' : '安排迭代'"
    width="min(630px,96vw)"
    append-to-body
    @close="plan = null">
    <el-form label-position="top"
      ><div class="delivery-grid">
        <el-form-item :label="extraTask ? '新增任务的迭代' : '目标迭代'" required
          ><el-select v-model="plan.sprintId" placeholder="选择迭代"
            ><el-option v-for="s in sprints" :key="s.id" :value="s.id" :label="s.name" /></el-select
        ></el-form-item>
        <el-form-item v-if="!extraTask" label="验收人" required
          ><el-select v-model="plan.acceptorId"
            ><el-option
              v-for="m in members.filter(can)"
              :key="m.id"
              :value="m.user_id"
              :label="m.nickname" /></el-select
        ></el-form-item>
      </div>
      <el-alert
        v-if="extraTask && card.requirementStatus === 'ACCEPTED'"
        type="warning"
        :closable="false"
        title="新增任务后，需求会回到进行中，未上线版本需要重新确认范围。" />
      <el-form-item v-if="!extraTask" label="验收条件" required
        ><el-input v-model="plan.criteria" type="textarea" :rows="3"
      /></el-form-item>
      <div v-for="(t, j) in plan.tasks" :key="j" class="task">
        <el-input v-model="t.name" placeholder="任务名称" maxlength="500" /><el-select
          v-model="t.ownerId"
          clearable
          filterable
          placeholder="待分配"
          ><el-option
            v-for="m in members.filter((m) => m.enabled && m.role !== 'GUEST')"
            :key="m.id"
            :value="m.user_id"
            :label="m.nickname" /></el-select
        ><el-button text icon="Delete" @click="plan.tasks.splice(j, 1)" />
      </div>
      <el-button text type="primary" icon="Plus" @click="plan.tasks.push({ name: '' })">添加任务</el-button></el-form
    >
    <template #footer
      ><el-button @click="plan = null">取消</el-button
      ><el-button type="primary" :loading="busy" @click="commit('plan')">{{
        extraTask ? '保存任务' : '确认安排'
      }}</el-button></template
    >
  </el-dialog>
  <el-dialog
    v-if="verdict"
    :model-value="true"
    @close="verdict = null"
    append-to-body
    width="min(480px,95vw)"
    :title="verdict.passed ? '确认验收通过' : '选择返工任务'">
    <el-checkbox-group v-if="!verdict.passed" v-model="verdict.returnedIds"
      ><el-checkbox v-for="t in detail.items" :key="t.id" :value="t.id">{{ t.name }}</el-checkbox></el-checkbox-group
    >
    <el-input
      v-model="verdict.note"
      type="textarea"
      :rows="3"
      :placeholder="verdict.passed ? '验收说明（选填）' : '退回原因（必填）'" />
    <template #footer
      ><el-button @click="verdict = null">取消</el-button
      ><el-button type="primary" :loading="busy" @click="commit('requirement-acceptance')">确认</el-button></template
    ></el-dialog
  >
</template>
<style scoped>
.pre {
  white-space: pre-wrap;
  line-height: 1.8;
  overflow-wrap: anywhere;
}
.task {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 30% 44px;
  gap: 8px;
  margin-bottom: 12px;
}
</style>
