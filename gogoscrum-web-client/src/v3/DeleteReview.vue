<script setup>
import { computed, ref } from 'vue'
import { api, STATUS, REQ_STATUS, codeLabel } from './core'
import { ElMessage } from 'element-plus'
const props = defineProps({ projectId: String, team: Boolean })
const emit = defineEmits(['deleted'])
const target = ref(null),
  rows = ref([]),
  busy = ref(false),
  ready = ref(false),
  search = ref('')
const label = computed(() => (props.team ? '小组' : '迭代'))
const kind = { TASK: '任务', REQUIREMENT: '需求', EVENT: '事件', STORY: '节点展示' }
const shown = computed(() =>
  rows.value.filter((x) =>
    [x.code, x.name, x.owner_name, x.sprint_name, x.state, kind[x.kind]]
      .join(' ')
      .toLowerCase()
      .includes(search.value.trim().toLowerCase())
  )
)
const root = computed(() => '/projects/' + props.projectId)
function link(x) {
  if (x.kind === 'TASK') return { path: root.value + '/tasks', query: { task: x.id } }
  if (x.kind === 'REQUIREMENT') return root.value + '/requirements/' + x.id
  if (x.kind === 'EVENT') return { path: root.value + '/overview', query: { event: x.id } }
}
async function refresh() {
  busy.value = true
  ready.value = false
  search.value = ''
  try {
    const data = await api.get(
      root.value + (props.team ? '/teams/' : '/sprints/') + target.value.id + '/deletion-blockers'
    )
    rows.value = data.map((x) => ({
      ...x,
      state: (x.kind === 'TASK' ? STATUS : REQ_STATUS)[x.status]?.name,
      code: x.kind === 'TASK' ? codeLabel(x.code, 'TASK') : x.code
    }))
    ready.value = true
  } catch {
    rows.value = []
  } finally {
    busy.value = false
  }
}
function open(item) {
  target.value = item
  refresh()
}
defineExpose({ open })
async function remove() {
  if (busy.value || !ready.value || rows.value.length) return
  busy.value = true
  try {
    await api.del((props.team ? root.value + '/teams/' : '/sprints/') + target.value.id)
    ElMessage.success(label.value + '已删除')
    target.value = null
    emit('deleted')
  } catch {
    await refresh()
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-dialog
    v-if="target"
    :model-value="true"
    append-to-body
    :title="'删除' + label + ' · ' + target.name"
    width="min(640px,94vw)"
    :close-on-click-modal="false"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @close="target = null">
    <section v-loading="busy" class="review">
      <template v-if="ready && rows.length">
        <strong>{{ team ? '还有未完成工作' : '还有关联记录' }} · {{ rows.length }} 项</strong>
        <p>
          {{
            team
              ? '先在任务详情中更换所属小组，或完成归档。成员仍会留在项目内。'
              : '只能删除空迭代。请先调整关联记录的所属迭代。已有历史工作无法移走时请保留迭代。'
          }}
        </p>
        <p v-if="rows.some((x) => x.kind === 'STORY')">
          请先备份需要保留的节点内容，再到「编辑」清空展示内容。仅撤下展示仍会保留原记录。
        </p>
        <el-input
          v-if="rows.length > 5"
          v-model="search"
          clearable
          placeholder="搜索编号、名称、负责人或状态"
          prefix-icon="Search" />
        <div class="items">
          <div v-for="x in shown" :key="x.kind + x.id" class="item">
            <span class="category">{{ kind[x.kind] }}</span>
            <div>
              <router-link v-if="link(x)" :to="link(x)" target="_blank" rel="noopener" title="在新标签页打开"
                >{{ x.code }} {{ x.name }} ↗</router-link
              >
              <span v-else>{{ x.name }}</span>
              <small>{{ [x.state, x.owner_name, team && x.sprint_name].filter(Boolean).join(' · ') }}</small>
            </div>
          </div>
          <p v-if="!shown.length">未找到匹配项，请清空搜索条件。</p>
        </div>
      </template>
      <p v-else-if="ready">确认删除「{{ target.name }}」？{{ team ? '成员不会被移出项目。' : '此操作无法撤销。' }}</p>
      <p v-else-if="!busy">无法核对关联记录，请重新检查。</p>
    </section>
    <template #footer>
      <el-button :disabled="busy" @click="target = null">{{ rows.length ? '关闭' : '取消' }}</el-button>
      <el-button v-if="ready && !rows.length" type="danger" :loading="busy" @click="remove">确认删除</el-button>
      <el-button v-else type="primary" :loading="busy" @click="refresh">重新检查</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
.review {
  min-height: 52px;
  line-height: 1.65;
}
.review strong {
  font-size: 16px;
  color: var(--el-text-color-primary);
}
.review p {
  margin: 6px 0 12px;
}
.items {
  max-height: 42vh;
  overflow: auto;
  margin-top: 8px;
}
.item {
  display: flex;
  gap: 10px;
  padding: 11px 0;
  border-top: 1px solid var(--el-border-color-lighter);
  overflow-wrap: anywhere;
}
.item .category {
  flex-shrink: 0;
  align-self: flex-start;
  padding: 1px 7px;
  font-size: 12px;
  border-radius: 4px;
  color: var(--el-color-primary-dark-2);
  background: var(--el-color-primary-light-9);
}
.item a {
  color: var(--el-color-primary-dark-2);
  text-decoration: none;
}
.item a:hover {
  text-decoration: underline;
}
.item small {
  display: block;
  color: var(--el-text-color-regular);
  font-size: 12px;
}
</style>
