<script setup>
// 需求列表（9.2）。组长只看到设计已归档的需求（服务端过滤）。
import { ref, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Page from '@/delivery/Layout.vue'
import ReqForm from './ReqForm.vue'
import { api, useMe, useLive, loadOptions, REQ_STATUS, PRIORITY, day, codeLabel } from './core'
const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const me = useMe()
const rows = ref([])
const loading = ref(false)
const status = ref(route.query.status && REQ_STATUS[route.query.status] ? route.query.status : '')
const sprintId = ref('')
const keyword = ref('')
const sprints = ref([])
loadOptions(p).then((o) => (sprints.value = o.sprints))
async function load() {
  loading.value = true
  try {
    rows.value = await api.get('/projects/' + p + '/requirements', { sprintId: sprintId.value || undefined })
  } finally {
    loading.value = false
  }
}
load()
useLive(load)
const statusOptions = computed(() => {
  if (me.value.settings?.design_review_enabled || rows.value.some(r => r.status === 'REVIEWING')) return REQ_STATUS
  return Object.fromEntries(Object.entries(REQ_STATUS).filter(([key]) => key !== 'REVIEWING'))
})
const counts = computed(() => rows.value.reduce((m, r) => ((m[r.status] = (m[r.status] || 0) + 1), m), {}))
const shown = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return rows.value.filter((r) => (!status.value || r.status === status.value) && (!kw || (r.code + ' ' + r.name).toLowerCase().includes(kw)))
})
const creating = ref(false)
const open = (r) => router.push('/projects/' + p + '/requirements/' + r.id)
const leadOnly = computed(() => !(me.value.can?.pm || me.value.can?.product || me.value.admin))
const pct = (r) => (r.task_total ? Math.round((r.task_done * 100) / r.task_total) : 0)
</script>
<template>
  <Page title="需求" :caption="leadOnly ? '这里只显示设计已归档的需求，可查看设计并据此安排任务。' : '负责人编写并提交设计，归档后即可拆解工作任务。项目开启评审时，须先通过评审。'">
    <template #actions>
      <el-button v-if="me.can?.createRequirement" type="primary" icon="Plus" @click="creating = true">新建需求</el-button>
    </template>
    <el-tabs v-model="status" class="status-tabs">
      <el-tab-pane :label="'全部 ' + rows.length" name="" />
      <el-tab-pane v-for="(s, k) in statusOptions" :key="k" :label="s.name + ' ' + (counts[k] || 0)" :name="k" />
    </el-tabs>
    <div class="delivery-tools">
      <el-select v-model="sprintId" clearable placeholder="全部迭代" aria-label="迭代" @change="load">
        <el-option v-for="s in sprints" :key="s.id" :label="s.name" :value="s.id" />
      </el-select>
      <el-input v-model="keyword" clearable placeholder="搜索编号或名称" prefix-icon="Search" style="width: 220px" aria-label="搜索需求" />
    </div>
    <el-table :data="shown" v-loading="loading" row-class-name="clickable" @row-click="open" empty-text="没有需求">
      <el-table-column label="编号" prop="code" width="100" />
      <el-table-column label="需求" min-width="240">
        <template #default="{ row }">
          <div class="rname"><span class="dot" :style="{ background: PRIORITY[row.priority]?.color }" :title="'优先级：' + PRIORITY[row.priority]?.name" />{{ row.name }}</div>
          <el-tag v-if="row.design_overdue" size="small" type="danger" effect="plain">设计已超期</el-tag>
          <el-tag v-if="row.task_overdue" size="small" type="danger" effect="plain">{{ row.task_overdue }} 项任务延期</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="110">
        <template #default="{ row }"><el-tag :type="REQ_STATUS[row.status]?.tag" effect="light">{{ REQ_STATUS[row.status]?.name }}</el-tag></template>
      </el-table-column>
      <el-table-column label="负责人" prop="owner_name" width="90" />
      <el-table-column v-if="me.settings?.design_review_enabled || rows.some(r => r.status === 'REVIEWING')" label="评审人" prop="reviewer_name" width="90" />
      <el-table-column label="设计" width="110">
        <template #default="{ row }">
          <span v-if="row.design_version">第 {{ row.design_version }} 版</span>
          <span v-else-if="row.design_due && (me.settings?.design_review_enabled || row.status === 'REVIEWING')" class="muted">截止 {{ day(row.design_due) }}</span>
          <span v-else class="muted">尚未归档</span>
        </template>
      </el-table-column>
      <el-table-column label="任务进度" width="170">
        <template #default="{ row }">
          <template v-if="row.task_total">
            <el-progress :percentage="pct(row)" :stroke-width="8" :format="() => row.task_done + '/' + row.task_total" />
          </template>
          <span v-else class="muted">未拆解</span>
        </template>
      </el-table-column>
      <el-table-column label="迭代" prop="sprint_name" width="120" show-overflow-tooltip />
      <el-table-column label="来源" prop="source" width="90" />
    </el-table>
    <ReqForm v-model="creating" :sprint-id="sprintId" @saved="open" />
  </Page>
</template>
<style scoped>
.status-tabs :deep(.el-tabs__header) { margin-bottom: 10px; }
.rname { font-weight: 500; margin-bottom: 2px; }
.rname + .el-tag, .el-tag + .el-tag { margin-right: 4px; }
.dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 6px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
:deep(.clickable) { cursor: pointer; }
</style>
