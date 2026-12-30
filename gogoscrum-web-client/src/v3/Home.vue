<script setup>
// 进入项目时按角色跳到首页：项目经理、产品经理到总览，其他正式成员到我的任务，访客到看板。
import { onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { loadMe } from './core'
const route = useRoute()
const router = useRouter()
onMounted(async () => {
  const p = route.params.projectId
  try {
    const me = await loadMe(p)
    if (!me || route.params.projectId !== p) return
    router.replace({ path: '/projects/' + p + '/' + (me.home || 'board'), query: route.query })
  } catch {
    if (route.params.projectId === p) router.replace({ name: 'MyProjects' })
  }
})
</script>
<template>
  <div v-loading="true" style="height: 200px" />
</template>
