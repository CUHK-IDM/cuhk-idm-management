<script setup>
import { useRoute, useRouter } from 'vue-router'
import TestPlanList from './TestPlanList.vue'
import TestRunList from './TestRunList.vue'
import TestReportList from './TestReportList.vue'
const route = useRoute()
const router = useRouter()
function change(view) {
  router.push({ name: 'TestPlanList', query: view !== 'plans' ? { view } : {} })
}
</script>

<template>
  <div class="test-workspace">
    <el-tabs :model-value="route.query.view || 'plans'" @tab-change="change">
      <el-tab-pane name="plans" label="计划列表" />
      <el-tab-pane name="runs" label="全部执行记录" />
      <el-tab-pane name="reports" label="全部报告" />
    </el-tabs>
    <TestRunList v-if="route.query.view === 'runs'" />
    <TestReportList v-else-if="route.query.view === 'reports'" />
    <TestPlanList v-else />
  </div>
</template>

<style scoped>
.test-workspace {
  padding: 6px 24px 24px;
  height: 100%;
  overflow: auto;
  box-sizing: border-box;
}
.test-workspace :deep(.page) {
  padding: 0;
  height: auto;
}
</style>
