<script setup>
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { api, full, plain, codeLabel } from './core'

const props = defineProps({ snapshot: Object })
defineEmits(['open'])
const route = useRoute()
const page = ref(1)
const rows = ref([])
const loading = ref(false)
const failed = ref(false)
const refresh = ref(0)

watch([page, () => props.snapshot, () => route.params.projectId, refresh], async ([index, data, project], _, cleanup) => {
  let active = true
  cleanup(() => { active = false })
  const last = Math.max(1, Math.ceil(data.progressCount / 20))
  if (index > last) {
    page.value = last
    return
  }
  loading.value = true
  failed.value = false
  rows.value = []
  try {
    const result = await api.get('/projects/' + project + '/my-work/progress?page=' + index)
    if (active) rows.value = result
  } catch {
    if (active) failed.value = true
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })
</script>
<template>
  <section v-loading="loading" class="submissions" aria-label="我的进展">
    <el-button v-if="failed" @click="refresh++">重新获取进展</el-button>
    <el-empty v-else-if="!loading && !rows.length" description="还没有提交进展" :image-size="72" />
    <button v-for="row in rows" :key="row.id" type="button" class="submission" @click="$emit('open', { id: row.issue_id })">
      <time>{{ full(row.created_at) }}</time>
      <span>
        <strong>{{ codeLabel(row.code) }} · {{ row.name }}</strong>
        <span class="excerpt">{{ plain(row.content) }}</span>
      </span>
      <span class="meta">
        <span v-if="row.output_count">{{ row.output_count }} 项成果</span>
        <span v-if="row.file_count">{{ row.file_count }} 个附件</span>
        <span>查看任务 ›</span>
      </span>
    </button>
    <el-pagination v-if="snapshot.progressCount > 20" v-model:current-page="page" :page-size="20" :total="snapshot.progressCount" layout="prev, pager, next" />
  </section>
</template>
<style scoped>
.submissions { min-height: 90px; }
.submission { display: grid; width: 100%; grid-template-columns: 130px 1fr auto; gap: 16px; text-align: left; align-items: start; background: var(--el-bg-color); color: var(--el-text-color-primary); padding: 16px; border: 1px solid var(--el-border-color-lighter); border-radius: 10px; margin: 0 0 10px; font: inherit; line-height: 1.6; cursor: pointer; overflow-wrap: anywhere; }
.submission:hover, .submission:focus-visible { border-color: var(--el-color-primary); }
time, .meta { font-size: 13px; color: var(--el-text-color-secondary); }
.excerpt { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 3; overflow: hidden; color: var(--el-text-color-regular); margin-top: 4px; }
.meta { display: flex; flex-wrap: wrap; gap: 12px; }
.meta span:last-child { color: var(--el-color-primary); }
@media (max-width: 850px) { .submission { grid-template-columns: 1fr; gap: 6px; } }
</style>
