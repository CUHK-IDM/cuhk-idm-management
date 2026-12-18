<script setup>
import { computed, ref, onMounted } from 'vue'
import { useTeam, projectPath, get } from './shared'
import Layout from './Layout.vue'
import store from '@/modules/store'
const { p, teams } = useTeam(),
  releases = ref([]),
  query = ref({}),
  stats = ref({}),
  dates = ref()
const sprints = store.get('project')?.sprints?.filter((s) => !s.backlog) || []
async function load() {
  stats.value = (
    await get(projectPath(p) + '/metrics', { params: { ...query.value, from: dates.value?.[0], to: dates.value?.[1] } })
  ).data
}
onMounted(async () => {
  await load()
  releases.value = (await get(projectPath(p) + '/releases')).data
})
const cards = computed(() => {
  const s = stats.value
  const pct = (a, b) => (+b ? Math.round((100 * (+a || 0)) / +b) + '%' : '—')
  return [
    ['任务完成率', pct(s.done, s.total), (s.done || 0) + ' / ' + (s.total || 0)],
    ['需求验收进度',pct(s.accepted,s.requirements),(s.accepted||0)+' / '+(s.requirements||0)],
    ['平均交付周期', s.hours ?? '—', '小时'],
    ['待测试', s.testing || 0, '张卡片'],
    ['平均测试等待', s.test_hours ?? '—', '小时'],
    ['阻塞任务', s.blocked || 0, '张卡片'],
    ['缺陷关闭率', pct(s.closed, s.bugs), (s.closed || 0) + ' / ' + (s.bugs || 0)],
    ['用例通过率', pct(s.passed, s.cases), (s.passed || 0) + ' / ' + (s.cases || 0)],
    ['上线次数', s.published || 0, '次'],
    ['回退次数', s.rolled || 0, '次']
  ]
})
</script>
<template>
  <Layout
    title="项目概览"
    caption="按工作项和测试计划的创建时间、版本的实际操作时间统计。平均时长仅计算已有完整记录的事项。">
    <div class="delivery-tools">
      <el-select clearable v-model="query.sprintId" @change="load" placeholder="全部迭代"
        ><el-option v-for="s in sprints" :key="s.id" :value="s.id" :label="s.name"
      /></el-select>
      <el-select clearable v-model="query.teamId" @change="load" placeholder="全部小组"
        ><el-option v-for="t in teams" :key="t.id" :value="t.id" :label="t.name"
      /></el-select>
      <el-select clearable v-model="query.releaseId" @change="load" placeholder="全部版本"
        ><el-option v-for="v in releases" :key="v.id" :value="v.id" :label="v.version_no"
      /></el-select>
      <el-date-picker
        type="daterange"
        value-format="YYYY-MM-DD"
        v-model="dates"
        @change="load"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        style="max-width: 280px" />
    </div>
    <div class="metrics">
      <div class="delivery-card" v-for="[title, val, caption] in cards" :key="title">
        {{ title }}<strong>{{ val }}</strong
        ><span class="delivery-muted">{{ caption }}</span>
      </div>
    </div>
  </Layout>
</template>
<style scoped>
.metrics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 16px;
}
.metrics strong {
  display: block;
  font-size: 32px;
  font-weight: 600;
  margin: 12px 0;
  color: var(--el-color-primary);
}
</style>
