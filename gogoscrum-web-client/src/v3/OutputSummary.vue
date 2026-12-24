<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Page from '@/delivery/Layout.vue'
import { useMe } from './core'
import OutputFeed from './OutputFeed.vue'
import TaskDelivery from './TaskDelivery.vue'
import GitHubInbox from './GitHubInbox.vue'

const route = useRoute(), router = useRouter(), me = useMe()
const manager = computed(() => me.value.can.manageSettings || me.value.roles.includes('LEAD'))
const view = computed({
  get: () => route.query.view === 'claims' ? 'claims' : route.query.view === 'task' && manager.value ? 'task' : 'feed',
  set: value => router.replace({ query: value === 'feed' ? {} : { view: value } })
})
</script>
<template>
  <Page title="成果汇总" caption="按时间查看成果链接和已提交的测试报告。未匹配账号或任务的 GitHub 提交可在「提交认领」中处理。">
    <el-radio-group v-model="view" aria-label="成果视图" class="views">
      <el-radio-button value="feed">成果记录</el-radio-button>
      <el-radio-button value="claims">提交认领</el-radio-button>
      <el-radio-button v-if="manager" value="task">按任务</el-radio-button>
    </el-radio-group>
    <GitHubInbox v-if="view === 'claims'" />
    <TaskDelivery v-else-if="view === 'task'" />
    <OutputFeed v-else />
  </Page>
</template>
<style scoped>
.views { margin: 0 0 18px; }
</style>
