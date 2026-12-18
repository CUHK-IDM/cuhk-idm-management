<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRoute } from 'vue-router'
import IssueEdit from '@/components/issue/IssueEdit.vue'
import Layout from './Layout.vue'
import { useTeam, projectPath, get, names, options, user, fmt } from './shared'
const route = useRoute(),
  mode = route.params.mode
const { p, teams, team, me, member } = useTeam()
const views = { mine: '我的任务', bugs: '缺陷列表', blocked: '阻塞中', test: '待测试', all: '全部任务' }
const pending = ref(0),
  helps = ref([]),
  opened = ref(['active', 'backlog'])
const items = ref([]),
  releases = ref([]),
  release = ref(),
  group = ref(),
  key = ref(''),
  editing = ref(),
  onlyOpen = ref(true)
function closeCard() {
  editing.value = null
  load()
}
async function load() {
  items.value = (await get(projectPath(p) + '/work-queue', { params: { mode } })).data
  if (mode === 'mine') {
    const [reviews, blockers] = await Promise.all(
      ['accept', 'blocked'].map((view) => get(projectPath(p) + '/work-queue', { params: { mode: view } }))
    )
    pending.value = reviews.data.length
    helps.value = blockers.data.filter((b) => b.helper_id === user())
  }
  releases.value = (await get(projectPath(p) + '/releases')).data
}
let timer
onMounted(() => {
  load()
  timer = setInterval(() => {
    if (!document.hidden && !editing.value) load()
  }, 12000)
})
onBeforeUnmount(() => clearInterval(timer))
const visible = computed(() =>
  items.value.filter((i) => {
    if (mode === 'blocked' && route.query.helper === 'me' && i.helper_id !== user()) return false
    if (
      (group.value && group.value !== i.team_id) ||
      (release.value && !options(i.versions).includes(release.value)) ||
      !(i.code + ' ' + i.name).toLowerCase().includes(key.value.toLowerCase())
    )
      return false
    return mode !== 'bugs' || !onlyOpen.value || !i.completed_time
  })
)
const sections = computed(() =>
  mode === 'mine'
    ? [
        { id: 'active', name: '我来处理', rows: visible.value.filter((i) => !i.backlog && i.stage !== 'TEST') },
        { id: 'testing', name: '等测试', rows: visible.value.filter((i) => i.stage === 'TEST') },
        { id: 'backlog', name: '未排期', rows: visible.value.filter((i) => i.backlog) }
      ]
    : [{ id: 'all', rows: visible.value }]
)
</script>
<template>
  <Layout
    :title="views[mode]"
    :caption="
      mode === 'mine'
        ? '分给你的未完成任务和缺陷，包含各轮迭代。'
        : mode === 'test'
          ? '已提交测试的任务和缺陷，所有项目成员都可以处理。'
          : visible.length + ' 项 · 点击标题查看详情'
    ">
    <template #actions
      ><el-button
        icon="Plus"
        type="primary"
        v-if="me && me.role !== 'GUEST' && ['bugs', 'mine'].includes(mode)"
        @click="
          editing = {
            type: mode === 'bugs' ? 'BUG' : 'TASK',
            owner: mode === 'mine' ? { id: user() } : null,

            priority: 'NORMAL',
            files: [],
            tags: []
          }
        "
        >{{ mode === 'bugs' ? '新建缺陷' : '新建任务' }}</el-button
      ></template
    >
    <div class="delivery-tools" v-if="mode === 'mine' && (pending || helps.length)">
      <el-button v-if="pending" type="primary" plain @click="$router.push(projectPath(p).slice(4) + '/work/accept')"
        >待我验收 · {{ pending }}</el-button
      >
      <el-button
        v-if="helps.length"
        type="warning"
        plain
        @click="$router.push({ path: projectPath(p).slice(4) + '/work/blocked', query: { helper: 'me' } })"
        >需要我协助 · {{ helps.length }}</el-button
      >
    </div>
    <div class="delivery-tools">
      <el-button v-if="mode === 'blocked' && route.query.helper" @click="$router.replace({ query: {} })"
        >仅看我协助的 · 清除</el-button
      >
      <el-select clearable v-model="group" placeholder="全部小组"
        ><el-option v-for="g in teams" :key="g.id" :label="g.name" :value="g.id"
      /></el-select>
      <el-button v-if="me?.teams" @click="group = options(me.teams)[0]">本组</el-button>
      <el-select clearable v-model="release" placeholder="全部版本"
        ><el-option v-for="v in releases" :key="v.id" :label="v.version_no" :value="v.id"
      /></el-select>
      <el-input style="width: 210px" v-model="key" clearable placeholder="搜索标题或编号" prefix-icon="Search" />
      <el-checkbox v-if="mode === 'bugs'" v-model="onlyOpen">仅未关闭</el-checkbox>
    </div>
    <section v-for="s in sections" :key="s.id" style="margin-bottom: 12px">
      <el-button
        v-if="mode === 'mine'"
        text
        :aria-expanded="opened.includes(s.id)"
        :icon="opened.includes(s.id) ? 'ArrowDown' : 'ArrowRight'"
        @click="opened = opened.includes(s.id) ? opened.filter((i) => i !== s.id) : [...opened, s.id]"
        >{{ s.name }} · {{ s.rows.length }}</el-button
      >
      <el-table
        v-if="mode !== 'mine' || opened.includes(s.id)"
        :data="s.rows"
        empty-text="没有符合条件的工作"
        @row-click="(row) => (editing = row)"
        style="cursor: pointer"
        ><el-table-column prop="code" label="编号" width="104" /><el-table-column label="类型" width="80"
          ><template #default="{ row }">{{ names[row.type] }}</template></el-table-column
        >
        <el-table-column label="标题" min-width="200"
          ><template #default="{ row }"
            ><el-link type="primary">{{ row.name }}</el-link>
            <div v-if="row.block_reason" style="color: var(--el-color-danger)">阻塞 · {{ row.block_reason }}</div>
            <div v-if="row.stage === 'DEV' && row.return_note" class="delivery-muted">
              退回原因 · {{ row.return_note }}
            </div></template
          ></el-table-column
        >
        <el-table-column v-if="mode === 'test'" label="提交时间" width="170"
          ><template #default="{ row }">{{ fmt(row.stage_since) }}</template></el-table-column
        >
        <el-table-column v-if="mode === 'test'" label="验证方式" width="106"
          ><template #default="{ row }">{{
            row.code_change || row.type === 'BUG' ? '执行用例' : '人工验证'
          }}</template></el-table-column
        >
        <el-table-column v-if="mode === 'blocked'" label="协助人"
          ><template #default="{ row }">{{ member(row.helper_id) }}</template></el-table-column
        >
        <el-table-column v-if="mode === 'blocked'" label="预计解除时间" width="175"
          ><template #default="{ row }">{{ fmt(row.until_at) }}</template></el-table-column
        >
        <el-table-column v-if="mode === 'mine'" label="所属迭代"
          ><template #default="{ row }">{{ row.backlog ? '未排期' : row.sprint_name }}</template></el-table-column
        >
        <el-table-column v-if="mode === 'bugs'" label="小组"
          ><template #default="{ row }">{{ team(row.team_id) }}</template></el-table-column
        ><el-table-column v-if="mode !== 'mine'" prop="nickname" label="负责人" /><el-table-column
          prop="label"
          label="状态"
      /></el-table>
    </section>
    <IssueEdit
      v-if="editing"
      :issue="editing"
      :editIssueId="editing.id"
      :projectId="p"
      @issueFormClosed="closeCard"
      @onIssueUpdated="load" />
  </Layout>
</template>
