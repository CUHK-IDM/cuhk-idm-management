<script setup>
// 项目左侧导航：菜单由服务端按角色给出（/projects/{p}/me 的 menus）。
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useMe } from './core'
defineProps({ collapsed: Boolean })
const route = useRoute()
const me = useMe()
const base = computed(() => '/projects/' + route.params.projectId + '/')
const ALL = {
  overview: ['项目总览', 'DataAnalysis', 'overview'],
  my: ['我的任务', 'User', 'my'],
  board: ['看板', 'Grid', 'board'],
  requirements: ['需求', 'Box', 'requirements'],
  tasks: ['任务', 'Tickets', 'tasks'],
  cases: ['测试用例', 'List', 'cases'],
  outputs: ['成果汇总', 'Collection', 'outputs'],
  sprints: ['迭代', 'Calendar', 'sprints'],
  discussions: ['讨论区', 'ChatDotRound', 'discussions'],
  resources: ['项目资源', 'Monitor', 'resources'],
  knowledge: ['知识库', 'Reading', 'knowledge'],
  settings: ['项目设置', 'Setting', 'details']
}
const items = computed(() => (me.value.menus || []).map((k) => ALL[k]).filter(Boolean))
const current = computed(() => {
  const path = route.path.slice(base.value.length)
  if (/^doc\//.test(path)) return 'knowledge'
  if (['teams', 'tags', 'invitations'].includes(path)) return 'details'
  return Object.values(ALL)
    .map((x) => x[2])
    .find((k) => path === k || path.startsWith(k + '/'))
})
</script>
<template>
  <el-menu class="left-menu" :collapse="collapsed" :collapse-transition="false" :default-active="base + current" router>
    <el-menu-item v-for="[title, icon, to] in items" :key="to" :index="base + to" :class="{ 'project-settings': to === 'details' }">
      <el-icon><component :is="icon" /></el-icon>
      <template #title>{{ title }}</template>
    </el-menu-item>
  </el-menu>
</template>
