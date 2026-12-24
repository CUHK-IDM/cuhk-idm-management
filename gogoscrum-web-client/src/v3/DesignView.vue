<script setup>
// 任务详情中的「需求设计」页签：只读显示最新归档版本。
import { ref, onMounted } from 'vue'
import Attach from './Attach.vue'
import { api, day } from './core'
const props = defineProps({ taskId: { type: String, required: true } })
const d = ref(null)
onMounted(async () => (d.value = await api.get('/tasks/' + props.taskId + '/design')))
</script>
<template>
  <div v-if="!d" class="muted">加载中…</div>
  <div v-else>
    <p class="muted">
      「{{ d.requirement_name }}」第 {{ d.version || 0 }} 版设计
      <template v-if="d.author_name">，作者 {{ d.author_name }}</template>
      <template v-if="d.reviewed_at">，{{ day(d.reviewed_at) }} 归档</template>
      <template v-if="d.changed_from">（任务创建时为第 {{ d.changed_from }} 版，设计已变更，请核对）</template>
    </p>
    <div class="rich" v-html="d.content || '<p>暂无设计内容</p>'" />
    <template v-if="d.files?.length">
      <h4>设计附件</h4>
      <Attach :model-value="d.files" readonly />
    </template>
  </div>
</template>
<style scoped>
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.rich { line-height: 1.8; font-size: 14px; overflow-x: auto; }
h4 { font-size: 13px; margin: 14px 0 6px; }
</style>
