<script setup>
// 测试用例页签（7.3）：创建者、项目经理、本组组长可以增删改；指定测试人在待测试或测试中可以补充用例并加入本轮。
import { ref, watch, computed } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import CaseEdit from './CaseEdit.vue'
import { api, changed } from './core'
const props = defineProps({ task: { type: Object, required: true } })
const emit = defineEmits(['refresh'])
const route = useRoute()
const cases = ref([])
const editing = ref(null)
const draft = ref(null)
const saving = ref(false)
const canEdit = computed(() => props.task.actions?.editCases !== undefined)
const canAddInTest = computed(() => props.task.actions?.addCaseInTest !== undefined)
async function load() {
  cases.value = await api.get('/tasks/' + props.task.id + '/cases')
}
watch(() => [props.task.id, props.task.revision], load, { immediate: true })
function start(c) {
  editing.value = c ? c.id : 'new'
  draft.value = c
    ? { revision: c.revision, name: c.name, precondition: c.precondition, steps: [...(c.steps || [''])], expected: c.expected, importance: c.importance }
    : { name: '', precondition: '', steps: [''], expected: '', importance: 'NORMAL' }
}
async function save() {
  saving.value = true
  try {
    const body = { ...draft.value, steps: draft.value.steps.filter((s) => s && s.trim()) }
    cases.value =
      editing.value === 'new'
        ? await api.post('/tasks/' + props.task.id + '/cases', body)
        : await api.put('/tasks/' + props.task.id + '/cases/' + editing.value, body)
    editing.value = null
    changed()
    emit('refresh')
  } catch {
    /* 已提示 */
  } finally {
    saving.value = false
  }
}
async function remove(c) {
  await ElMessageBox.confirm('删除用例「' + c.name + '」？已开始的测试轮次仍使用提交测试时的用例快照。', '删除测试用例', {
    confirmButtonText: '删除用例',
    cancelButtonText: '取消',
    type: 'warning'
  })
  cases.value = await api.del('/tasks/' + props.task.id + '/cases/' + c.id)
  changed()
  emit('refresh')
}
// 从其他任务复制
const copying = ref(false)
const sources = ref([])
const source = ref('')
const sourceCases = ref([])
const picked = ref([])
async function openCopy() {
  copying.value = true
  const { tasks } = await api.get('/projects/' + route.params.projectId + '/tasks')
  sources.value = tasks.filter((t) => t.id !== props.task.id && t.case_count > 0)
}
watch(source, async (id) => {
  sourceCases.value = id ? await api.get('/tasks/' + id + '/cases') : []
  picked.value = sourceCases.value.map((c) => c.id)
})
async function copy() {
  cases.value = await api.post('/tasks/' + props.task.id + '/cases/copy', { fromTaskId: source.value, caseIds: picked.value })
  copying.value = false
  changed()
  emit('refresh')
}
</script>
<template>
  <div class="v3-cases">
    <div class="bar">
      <span class="muted">共 {{ cases.length }} 条。已开始的测试轮次使用提交测试时的快照，修改从下一轮生效。</span>
      <span>
        <el-button v-if="canEdit" size="small" @click="openCopy">从其他任务复制</el-button>
        <el-button v-if="canEdit || canAddInTest" size="small" type="primary" icon="Plus" @click="start(null)">{{ canAddInTest && !canEdit ? '补充用例' : '添加用例' }}</el-button>
      </span>
    </div>
    <div v-if="editing === 'new'" class="card edit">
      <p v-if="canAddInTest && !canEdit" class="muted">补充的用例标记为「测试补充」，立即加入本轮测试，并通知任务创建者。</p>
      <el-form label-position="top" @submit.prevent>
        <CaseEdit :model-value="draft" />
      </el-form>
      <el-button @click="editing = null">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存用例</el-button>
    </div>
    <el-empty v-if="!cases.length && editing !== 'new'" :image-size="60">
      <template #description>
        <p>任务还没有测试用例，执行成员无法确认完成。</p>
        <p v-if="!canEdit" class="muted">请联系任务创建者 {{ task.creator_name }} 补充用例。</p>
      </template>
    </el-empty>
    <div v-for="(c, i) in cases" :key="c.id" class="card">
      <template v-if="editing === c.id">
        <el-form label-position="top" @submit.prevent>
          <CaseEdit :model-value="draft" />
        </el-form>
        <el-button @click="editing = null">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存修改</el-button>
      </template>
      <template v-else>
        <div class="head">
          <b>{{ i + 1 }}. {{ c.name }}</b>
          <el-tag v-if="c.importance === 'CORE'" size="small" type="danger" effect="plain">核心</el-tag>
          <el-tag v-if="c.added_in_test" size="small" type="warning" effect="plain">测试补充</el-tag>
          <span class="grow" />
          <template v-if="canEdit">
            <el-button link size="small" @click="start(c)">修改</el-button>
            <el-button link size="small" type="danger" @click="remove(c)">删除</el-button>
          </template>
        </div>
        <div v-if="c.precondition" class="line"><span class="k">前置条件</span>{{ c.precondition }}</div>
        <div class="line">
          <span class="k">测试步骤</span>
          <ol>
            <li v-for="(s, j) in c.steps" :key="j">{{ s }}</li>
          </ol>
        </div>
        <div class="line"><span class="k">预期结果</span>{{ c.expected }}</div>
      </template>
    </div>
    <el-dialog v-model="copying" title="从其他任务复制用例" width="560px" append-to-body>
      <el-form label-position="top">
        <el-form-item label="来源任务" required>
          <el-select v-model="source" filterable placeholder="选择有测试用例的任务" style="width: 100%">
            <el-option v-for="t in sources" :key="t.id" :label="t.code + ' ' + t.name + '（' + t.case_count + ' 条）'" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="sourceCases.length" label="要复制的用例">
          <el-checkbox-group v-model="picked">
            <el-checkbox v-for="c in sourceCases" :key="c.id" :value="c.id" :label="c.name" />
          </el-checkbox-group>
          <div class="muted">复制后各自独立，修改不会互相影响。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="copying = false">取消</el-button>
        <el-button type="primary" :disabled="!picked.length" @click="copy">复制 {{ picked.length }} 条用例</el-button>
      </template>
    </el-dialog>
  </div>
</template>
<style scoped>
.bar { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 12px; flex-wrap: wrap; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.card { border: 1px solid var(--el-border-color-lighter); border-radius: 8px; padding: 12px 14px; margin-bottom: 10px; }
.card.edit { background: var(--el-fill-color-lighter); }
.head { display: flex; align-items: center; gap: 6px; margin-bottom: 6px; }
.grow { flex: 1; }
.line { font-size: 13px; line-height: 1.7; display: flex; gap: 8px; }
.line .k { color: var(--el-text-color-secondary); flex: none; width: 60px; }
.line ol { margin: 0; padding-left: 18px; }
</style>
