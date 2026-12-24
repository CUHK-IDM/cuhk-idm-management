<script setup>
import { ref, computed, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox, ElMessage } from 'element-plus'
import { api, full, ago, changed, useLive, useMe } from './core'
import Page from '@/delivery/Layout.vue'
import Attach from './Attach.vue'
import DiscussionEditor from './DiscussionEditor.vue'
const route = useRoute(),
  router = useRouter(),
  me = useMe()
const base = '/projects/' + route.params.projectId + '/discussions'
const id = route.params.topicId
const writable = computed(() => me.value.can.formal || me.value.admin)
const manager = computed(() => me.value.can.manageSettings)
const categories = ['需求讨论', '技术方案', '项目协调', '意见建议', '问答']
const labels = { TASK: '任务', REQ: '需求', NODE: '计划节点', EVENT: '项目事件' }
const topics = ref([]),
  detail = ref(null),
  options = ref([]),
  parent = ref(null),
  editor = ref(null)
const keyword = ref(route.query.q || ''),
  category = ref(route.query.cat || ''),
  state = ref(route.query.state || '')
const creating = ref(!!route.query.cite)
const filtered = computed(() =>
  topics.value.filter(
    (x) =>
      (!category.value || x.category === category.value) &&
      (!state.value ||
        (state.value === 'closed' ? x.closed : state.value === 'solved' ? x.accepted_id : !x.closed && !x.accepted_id))
  )
)
const postsById = computed(() => new Map((detail.value?.posts || []).map((item) => [item.id, item])))
const answer = computed(() => detail.value?.posts.find((x) => x.id === detail.value.accepted_id))
const statuses = { all: '全部', open: '讨论中', solved: '已解决', closed: '已关闭' }
function browse(target) {
  router.push({
    path: base + (target ? '/' + target : ''),
    query: { q: keyword.value || undefined, cat: category.value || undefined, state: state.value || undefined }
  })
}
let seq = 0,
  timer
async function load() {
  const request = ++seq
  try {
    const data = await api.get(id ? base + '/' + id : base, id ? undefined : { keyword: keyword.value })
    if (request !== seq) return
    if (id) detail.value = data
    else topics.value = data
    if (id || creating.value) await loadOptions()
  } catch {
    if (request === seq) {
      detail.value = null
      topics.value = []
      options.value = []
    }
  }
}
function startTopic() {
  creating.value = true
  loadOptions()
}
async function loadOptions() {
  options.value = await api.get(base + '/references')
}
onMounted(load)
useLive(load)
watch(keyword, () => {
  clearTimeout(timer)
  timer = setTimeout(load, 250)
})
onBeforeUnmount(() => clearTimeout(timer))
async function manage(action, postId) {
  const revision = detail.value.revision
  try {
    let reason
    if (action === 'delete') {
      const result = await ElMessageBox.prompt('原位置保留删除标记。请填写原因。', '删除回复', {
        inputValidator: (x) => (!!x?.trim() && x.length <= 300) || '请填写 1 至 300 字原因',
        confirmButtonText: '删除',
        cancelButtonText: '取消'
      })
      reason = result.value
    }
    await api.post(base + '/' + id + '/manage', { action, postId, reason, revision })
    changed()
    await load()
  } catch {
    await load()
  }
}
function openRef(r) {
  if (r.kind === 'REQ') router.push('/projects/' + route.params.projectId + '/requirements/' + r.id)
  else if (r.kind === 'EVENT') ElMessageBox.alert(r.label, '项目事件')
  else router.push({ query: { ...route.query, task: r.issue_id } })
}
function jump(pid) {
  document.getElementById('post-' + pid)?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}
async function reply(x) {
  parent.value = x
  await nextTick()
  editor.value?.scrollIntoView({ behavior: 'smooth' })
  editor.value?.querySelector('textarea')?.focus({ preventScroll: true })
}
async function sent() {
  parent.value = null
  await load()
  ElMessage.success('已发送')
}
</script>
<template>
  <Page title="讨论区" caption="项目成员实名交流，可关联需求、任务和时间节点。">
    <template #actions>
      <el-button v-if="id" @click="browse()">返回话题列表</el-button>
      <el-button
        v-if="writable"
        type="primary"
        icon="Plus"
        @click="startTopic"
        >发起讨论</el-button
      >
    </template>
    <template v-if="!id">
      <div class="delivery-tools filters">
        <el-input v-model="keyword" clearable maxlength="120" prefix-icon="Search" placeholder="搜索话题或回复" />
        <el-select v-model="category" clearable placeholder="全部分类" aria-label="分类"
          ><el-option v-for="c in categories" :key="c" :value="c"
        /></el-select>
        <el-radio-group v-model="state"
          ><el-radio-button v-for="(s, k) in statuses" :key="k" :value="k === 'all' ? '' : k">{{
            s
          }}</el-radio-button></el-radio-group
        >
      </div>
      <div class="board">
        <el-empty v-if="!filtered.length" description="暂无匹配话题" />
        <button v-for="t in filtered" :key="t.id" class="row" @click="browse(t.id)">
          <div class="headline">
            <el-tag v-if="t.pinned" size="small">置顶</el-tag><el-tag size="small" type="info">{{ t.category }}</el-tag
            ><strong>{{ t.title }}</strong> <el-tag v-if="t.accepted_id" type="success" size="small">已解决</el-tag
            ><el-tag v-if="t.closed" type="info" size="small">已关闭</el-tag>
          </div>
          <small>{{ t.author_name }}　·　{{ t.replies }} 条回复　·　{{ ago(t.updated_at) }}</small>
        </button>
      </div>
    </template>
    <section v-else-if="detail" class="board">
      <div class="headline tools">
        <el-tag>{{ detail.category }}</el-tag
        ><strong class="title">{{ detail.title }}</strong>
        <el-tag v-if="detail.closed" type="info">已关闭</el-tag>
        <template v-if="manager">
          <el-button link @click="manage(detail.pinned ? 'unpin' : 'pin')">{{
            detail.pinned ? '取消置顶' : '置顶'
          }}</el-button>
          <el-button link @click="manage(detail.closed ? 'reopen' : 'close')">{{
            detail.closed ? '重新开放' : '关闭讨论'
          }}</el-button>
        </template>
      </div>
      <div v-if="answer" class="result" @click="jump(answer.id)">
        已采纳 · {{ answer.author_name }}　{{ answer.body.slice(0, 100) }} ↗
      </div>
      <article v-for="x in detail.posts" :id="'post-' + x.id" :key="x.id">
        <small v-if="x.deleted_at">此回复已由管理人员移除</small>
        <template v-else>
          <div class="headline">
            <b>{{ x.author_name }}</b
            ><el-tag v-if="x.id === id" size="small">发起人</el-tag>
            <el-button v-if="x.parent_id" link @click="jump(x.parent_id)"
              >回复 {{ postsById.get(x.parent_id)?.author_name }} ↗</el-button
            >
            <small>{{ full(x.created_at) }}</small>
            <el-tag v-if="x.id === detail.accepted_id" type="success">已采纳</el-tag>
          </div>
          <p>
            <span v-for="(u, i) in x.mentions" :key="i" class="at">@{{ u }} </span>{{ x.body }}
          </p>
          <div class="headline">
            <template v-for="(r, i) in x.refs" :key="i">
              <el-tag v-if="r.restricted" type="info">受限或已移除的引用</el-tag>
              <button v-else class="cite" @click="openRef(r)">{{ labels[r.kind] }} · {{ r.label }} ↗</button>
            </template>
          </div>
          <Attach v-if="x.files?.length" :model-value="x.files" readonly />
          <div class="operations">
            <el-button v-if="writable && !detail.closed" link type="primary" @click="reply(x)">回复</el-button>
            <el-button
              v-if="x.id !== id && (manager || (writable && me.userId === detail.author_id))"
              link
              type="success"
              @click="manage(detail.accepted_id === x.id ? 'unaccept' : 'accept', x.id)"
              >{{ detail.accepted_id === x.id ? '取消采纳' : '采纳' }}</el-button
            >
            <el-button v-if="manager && x.id !== id" link type="danger" @click="manage('delete', x.id)">删除</el-button>
          </div>
        </template>
      </article>
      <div v-if="writable && !detail.closed" ref="editor" class="write">
        <DiscussionEditor
          :base="base"
          :topic="id"
          :options="options"
          :parent="parent"
          @done="sent"
          @cancel="parent = null" />
      </div>
    </section>
    <el-dialog
      v-if="writable"
      v-model="creating"
      title="发起讨论"
      width="min(680px,94vw)"
      append-to-body
      :close-on-click-modal="false"
      destroy-on-close>
      <DiscussionEditor
        :base="base"
        :categories="categories"
        :options="options"
        :cite="route.query.cite"
        @done="browse" />
    </el-dialog>
  </Page>
</template>
<style scoped>
.filters {
  flex-wrap: wrap;
  margin: 16px 0;
}
.filters .el-input {
  width: min(310px, 100%);
}
.filters .el-select {
  width: 145px;
}
.board {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-light);
  border-radius: 9px;
  overflow: hidden;
  overflow-wrap: anywhere;
}
.row {
  width: 100%;
  border: 0;
  background: none;
  text-align: left;
  font: inherit;
  color: inherit;
  cursor: pointer;
  display: flex;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  align-items: center;
}
.row:hover {
  background: var(--el-fill-color-light);
}
.row + .row,
article,
.write {
  border-top: 1px solid var(--el-border-color-lighter);
}
.row,
article,
.write,
.tools {
  padding: 18px 22px;
}
.headline {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-wrap: wrap;
  min-width: 0;
}
.title {
  font-size: 19px;
  flex: 1;
  min-width: 150px;
}
small {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
p {
  white-space: pre-wrap;
  line-height: 1.8;
}
.at {
  color: var(--el-color-primary);
}
.cite {
  max-width: 100%;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border: 0;
  padding: 6px 10px;
  border-radius: 6px;
  cursor: pointer;
  overflow-wrap: anywhere;
}
.result {
  background: var(--el-color-success-light-9);
  color: var(--el-color-success-dark-2);
  padding: 12px 22px;
  cursor: pointer;
}
.operations {
  text-align: right;
  margin-top: 8px;
}
.operations:empty {
  display: none;
}
.write {
  background: var(--el-fill-color-lighter);
}
</style>
