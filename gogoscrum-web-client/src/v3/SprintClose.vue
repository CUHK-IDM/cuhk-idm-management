<script setup>
// 结束迭代（第 3 章）：列出未完成的任务和需求，勾选后移入目标迭代，其余留在原迭代。
import { ref, watch, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { api, changed, STATUS, REQ_STATUS, codeLabel } from './core'
const props = defineProps({ sprint: Object })
const emit = defineEmits(['close', 'done'])
const data = ref(null)
const target = ref('')
const taskIds = ref([])
const reqIds = ref([])
const busy = ref(false)
watch(
  () => props.sprint,
  async (s) => {
    data.value = null
    if (!s) return
    try {
      data.value = await api.get('/sprints/' + s.id + '/close-preview')
      taskIds.value = data.value.tasks.map((t) => t.id)
      reqIds.value = data.value.requirements.map((r) => r.id)
      target.value = data.value.targets[0]?.id || ''
    } catch {
      emit('close')
    }
  },
  { immediate: true }
)
const status = (t) => (t.stage === 'TEST' ? t.sub_status : t.stage)
const moving = computed(() => taskIds.value.length + reqIds.value.length > 0)
async function submit() {
  if (moving.value && !target.value) return ElMessage.warning('请选择要移入的迭代，或取消勾选')
  busy.value = true
  try {
    await api.post('/sprints/' + props.sprint.id + '/close', {
      targetSprintId: moving.value ? target.value : null,
      taskIds: taskIds.value,
      requirementIds: reqIds.value
    })
    changed()
    ElMessage.success('迭代已结束')
    emit('done')
  } catch {
    /* 已提示 */
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-dialog :model-value="!!sprint" :title="'结束迭代：' + (sprint?.name || '')" width="680px" append-to-body @close="emit('close')">
    <div v-if="data" class="body">
      <p class="hint">结束后迭代的结束日期记为今天。未完成的工作可以一起移到下一个迭代；不勾选的保留在本迭代，仍可继续处理。</p>
      <el-form label-position="top" @submit.prevent>
        <el-form-item v-if="data.tasks.length || data.requirements.length" label="移入迭代" :required="moving">
          <el-select v-model="target" placeholder="选择目标迭代" style="width: 100%">
            <el-option v-for="s in data.targets" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
          <div v-if="!data.targets.length" class="hint">没有可移入的迭代，请先新建下一个迭代，或取消勾选全部工作</div>
        </el-form-item>
      </el-form>
      <template v-if="data.tasks.length">
        <h4>未完成的任务（{{ taskIds.length }}/{{ data.tasks.length }} 项将移入）</h4>
        <el-checkbox-group v-model="taskIds" class="list">
          <el-checkbox v-for="t in data.tasks" :key="t.id" :value="t.id">
            <span class="code">{{ codeLabel(t.code, 'TASK') }}</span> {{ t.name }}
            <span class="muted">· {{ STATUS[status(t)]?.name }} · {{ t.owner_name || '未指定' }}{{ t.requirement_name ? ' · ' + t.requirement_name : '' }}</span>
          </el-checkbox>
        </el-checkbox-group>
      </template>
      <template v-if="data.requirements.length">
        <h4>未完成的需求（{{ reqIds.length }}/{{ data.requirements.length }} 项将移入）</h4>
        <el-checkbox-group v-model="reqIds" class="list">
          <el-checkbox v-for="r in data.requirements" :key="r.id" :value="r.id">
            <span class="code">{{ codeLabel(r.code, 'REQUIREMENT') }}</span> {{ r.name }} <span class="muted">· {{ REQ_STATUS[r.status]?.name }}</span>
          </el-checkbox>
        </el-checkbox-group>
      </template>
      <el-empty v-if="!data.tasks.length && !data.requirements.length" description="本迭代的工作都已完成" :image-size="70" />
    </div>
    <div v-else v-loading="true" style="height: 160px" />
    <template #footer>
      <el-button @click="emit('close')">取消</el-button>
      <el-button type="primary" :loading="busy" :disabled="!data" @click="submit">结束迭代</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
.hint { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; margin: 0 0 10px; }
h4 { font-size: 13px; margin: 14px 0 6px; }
.list { display: flex; flex-direction: column; align-items: flex-start; max-height: 220px; overflow: auto; }
.list .el-checkbox { height: auto; line-height: 1.6; margin: 2px 0; white-space: normal; }
.code { font-family: monospace; color: var(--el-text-color-secondary); }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
</style>
