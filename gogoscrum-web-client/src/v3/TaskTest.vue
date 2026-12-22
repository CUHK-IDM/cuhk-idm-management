<script setup>
// 测试（6.6）：本轮信息 + 每条用例的结果录入；以及「测试记录」页签显示每一轮的每条结果。
import { ref, reactive, watch, computed } from 'vue'
import Attach from './Attach.vue'
import { api, full, changed } from './core'
const props = defineProps({ task: { type: Object, required: true }, mode: { type: String, default: 'run' } })
const emit = defineEmits(['refresh'])
const RESULT = { PASS: ['通过', 'success'], FAIL: ['不通过', 'danger'], BLOCKED: ['受阻', 'warning'] }
// ---------- 执行本轮 ----------
const round = computed(() => props.task.current_round)
const entries = reactive({})
const saving = ref(false)
watch(
  // 同版本的实时刷新会替换整个 task 对象，保留测试人正在填写的结果。
  [() => props.task.id, () => props.task.revision, () => round.value?.round_no],
  () => {
    for (const k of Object.keys(entries)) delete entries[k]
    const r = round.value
    if (!r) return
    for (const c of r.case_snapshot || []) {
      const got = (r.results || []).find((x) => x.case_id === c.id)
      entries[c.id] = { result: got?.result || '', actual: got?.actual || '', files: got?.files || [] }
    }
  },
  { immediate: true }
)
const filled = computed(() => Object.values(entries).filter((e) => e.result).length)
const total = computed(() => Object.keys(entries).length)
const body = () => ({
  revision: props.task.revision,
  results: Object.entries(entries)
    .filter(([, e]) => e.result)
    .map(([caseId, e]) => ({ caseId, result: e.result, actual: e.actual, fileIds: e.files.map((f) => f.id) }))
})
async function saveProgress() {
  saving.value = true
  try {
    await api.put('/tasks/' + props.task.id + '/test/results', body())
    changed()
    emit('refresh')
  } catch {
    /* 已提示 */
  } finally {
    saving.value = false
  }
}
async function conclude() {
  saving.value = true
  try {
    await api.post('/tasks/' + props.task.id + '/test/conclude', body())
    changed()
    emit('refresh')
  } catch {
    /* 已提示 */
  } finally {
    saving.value = false
  }
}
// ---------- 测试记录 ----------
const rounds = ref([])
watch(
  () => [props.mode, props.task.id, props.task.revision],
  async () => {
    if (props.mode === 'history') rounds.value = await api.get('/tasks/' + props.task.id + '/rounds')
  },
  { immediate: true }
)
const resultOf = (r, id) => (r.results || []).find((x) => x.case_id === id)
</script>
<template>
  <div class="v3-test">
    <template v-if="mode === 'run' && round">
      <div class="summary">
        <div><b>第 {{ round.round_no }} 轮</b> · 提交人 {{ round.submitter_name }} · {{ full(round.created_at) }}</div>
        <div class="line"><span class="k">完成说明</span>{{ round.summary }}</div>
        <div v-if="round.links?.length" class="line">
          <span class="k">成果链接</span>
          <span><a v-for="l in round.links" :key="l" :href="/^https?:/.test(l) ? l : undefined" target="_blank" rel="noopener" class="link">{{ l }}</a></span>
        </div>
        <div v-if="round.files?.length" class="line">
          <span class="k">附件</span><Attach :model-value="round.files" readonly />
        </div>
        <div class="line"><span class="k">通过条件</span><span class="pre">{{ task.criteria }}</span></div>
      </div>
      <div v-for="(c, i) in round.case_snapshot" :key="c.id" class="case" :class="entries[c.id]?.result">
        <div class="head">
          <b>{{ i + 1 }}. {{ c.name }}</b>
          <el-tag v-if="c.importance === 'CORE'" size="small" type="danger" effect="plain">核心</el-tag>
          <el-tag v-if="c.added_in_test" size="small" type="warning" effect="plain">测试补充</el-tag>
        </div>
        <div v-if="c.precondition" class="line"><span class="k">前置条件</span>{{ c.precondition }}</div>
        <div class="line"><span class="k">测试步骤</span><ol><li v-for="(s, j) in c.steps" :key="j">{{ s }}</li></ol></div>
        <div class="line"><span class="k">预期结果</span>{{ c.expected }}</div>
        <el-form v-if="entries[c.id]" label-position="top" class="entry" @submit.prevent>
          <el-form-item label="结果" required>
            <el-radio-group v-model="entries[c.id].result">
              <el-radio-button value="PASS">通过</el-radio-button>
              <el-radio-button value="FAIL">不通过</el-radio-button>
              <el-radio-button value="BLOCKED">受阻</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="实际结果" :required="entries[c.id].result && entries[c.id].result !== 'PASS'">
            <el-input v-model="entries[c.id].actual" type="textarea" :rows="2" maxlength="5000" placeholder="描述实际看到的现象，便于复现；不通过、受阻时必填" />
          </el-form-item>
          <el-form-item label="截图 / 附件">
            <Attach v-model="entries[c.id].files" />
          </el-form-item>
        </el-form>
      </div>
      <div class="footer">
        <span class="muted">已填写 {{ filled }} / {{ total }} 条。全部填写后才能提交；提交后不能修改。</span>
        <el-button :loading="saving" @click="saveProgress">保存进度</el-button>
        <el-tooltip :disabled="filled === total" content="还有用例没有填写结果" placement="top">
          <span><el-button type="primary" :loading="saving" :disabled="filled < total" @click="conclude">提交测试结论</el-button></span>
        </el-tooltip>
      </div>
    </template>
    <template v-else-if="mode === 'history'">
      <el-empty v-if="!rounds.length" description="还没有测试记录" :image-size="60" />
      <el-collapse v-else :model-value="[rounds[0]?.id]">
        <el-collapse-item v-for="r in rounds" :key="r.id" :name="r.id">
          <template #title>
            <b>第 {{ r.round_no }} 轮</b>
            <el-tag v-if="r.conclusion" size="small" :type="r.conclusion === 'PASS' ? 'success' : 'danger'" class="ml">{{ r.conclusion === 'PASS' ? '通过' : '不通过' }}</el-tag>
            <el-tag v-else size="small" type="info" class="ml">{{ r.started_at ? '测试中' : '待测试' }}</el-tag>
            <span class="muted ml">测试人 {{ r.tester_name }}{{ r.auto_assigned ? '（自动分配）' : '' }} · 提交 {{ full(r.created_at) }}{{ r.concluded_at ? ' · 结论 ' + full(r.concluded_at) : '' }}</span>
          </template>
          <div class="line"><span class="k">完成说明</span>{{ r.summary }}</div>
          <div v-if="r.links?.length" class="line"><span class="k">成果链接</span>{{ r.links.join('；') }}</div>
          <el-table :data="r.case_snapshot" size="small" class="results">
            <el-table-column label="用例" prop="name" min-width="180" />
            <el-table-column label="结果" width="90">
              <template #default="{ row }">
                <el-tag v-if="resultOf(r, row.id)" size="small" :type="RESULT[resultOf(r, row.id).result][1]">{{ RESULT[resultOf(r, row.id).result][0] }}</el-tag>
                <span v-else class="muted">未填写</span>
              </template>
            </el-table-column>
            <el-table-column label="实际结果" min-width="200">
              <template #default="{ row }">{{ resultOf(r, row.id)?.actual || '—' }}</template>
            </el-table-column>
          </el-table>
        </el-collapse-item>
      </el-collapse>
    </template>
  </div>
</template>
<style scoped>
.summary { background: var(--el-fill-color-lighter); border-radius: 8px; padding: 12px 14px; margin-bottom: 14px; font-size: 13px; }
.line { font-size: 13px; line-height: 1.7; display: flex; gap: 8px; }
.line .k { color: var(--el-text-color-secondary); flex: none; width: 60px; }
.line ol { margin: 0; padding-left: 18px; }
.pre { white-space: pre-wrap; }
.link { color: var(--el-color-primary); margin-right: 10px; }
.case { border: 1px solid var(--el-border-color-lighter); border-left: 4px solid var(--el-border-color); border-radius: 8px; padding: 12px 14px; margin-bottom: 10px; }
.case.PASS { border-left-color: var(--el-color-success); }
.case.FAIL { border-left-color: var(--el-color-danger); }
.case.BLOCKED { border-left-color: var(--el-color-warning); }
.head { display: flex; gap: 6px; align-items: center; margin-bottom: 4px; }
.entry { margin-top: 10px; }
.footer { display: flex; align-items: center; gap: 10px; justify-content: flex-end; position: sticky; bottom: 0; background: var(--el-bg-color); padding: 10px 0; flex-wrap: wrap; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.ml { margin-left: 8px; }
.results { margin-top: 8px; }
</style>
