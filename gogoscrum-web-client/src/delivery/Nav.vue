<script setup>
import { computed, ref, watch, nextTick } from 'vue'
import { useRoute } from 'vue-router'
const props = defineProps({ collapsed: Boolean })
const route = useRoute()
const base = computed(() => '/projects/' + route.params.projectId + '/')
const groups = [
  ['我的任务', 'User', 'work/mine'],
  ['需求', 'Box', 'requirements'],
  [
    '迭代与看板',
    'Calendar',
    [
      ['团队看板', 'boards'],
      ['迭代计划与历史', 'sprints']
    ]
  ],
  [
    '任务与缺陷',
    'Tickets',
    [
      ['全部任务', 'issues'],
      ['缺陷列表', 'work/bugs'],
      ['阻塞中', 'work/blocked']
    ]
  ],
  ['测试', 'CircleCheck', 'work/test'],
  ['版本发布', 'Promotion', 'releases'],
  ['知识库', 'Reading', 'knowledge'],
  ['项目设置', 'Setting', 'details']
]
const current = computed(() => {
  const path = route.path.slice(base.value.length).replace(/^doc\/.*/, 'knowledge')

  if (path.startsWith('test/')) return 'work/test'
  if (path === 'teams' || path === 'tags') return 'details'
  if (path === 'work/accept') return 'requirements'
  return groups
    .flatMap((g) => (typeof g[2] === 'string' ? [g[2]] : g[2].map((i) => i[1])))
    .sort((a, b) => b.length - a.length)
    .find((k) => path === k || path.startsWith(k + '/'))
})
const menu = ref()
watch(
  [current, () => props.collapsed],
  async () => {
    await nextTick()
    const group = groups.find((g) => Array.isArray(g[2]) && g[2].some((i) => i[1] === current.value))
    if (!props.collapsed && group) menu.value?.open(group[0])
  },
  { immediate: true }
)
</script>
<template>
  <el-menu
    ref="menu"
    class="left-menu"
    :collapse="collapsed"
    :collapse-transition="false"
    :default-active="base + current"
    router>
    <template v-for="[title, icon, items] in groups" :key="title">
      <el-menu-item
        v-if="typeof items === 'string'"
        :class="{ 'project-settings': items === 'details' }"
        :index="base + items"
        ><el-icon><component :is="icon" /></el-icon><template #title>{{ title }}</template></el-menu-item
      >
      <el-sub-menu v-else :index="title"
        ><template #title
          ><el-icon><component :is="icon" /></el-icon><span>{{ title }}</span></template
        >
        <el-menu-item v-for="[name, to] in items" :key="to" :index="base + to">{{ name }}</el-menu-item>
      </el-sub-menu>
    </template>
  </el-menu>
</template>
