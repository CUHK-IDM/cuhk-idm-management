<script setup>
// 顶栏通知（第 8 章 N01–N16）：未读数、最近 20 条、标记已读、点击跳转。
import { ref, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, ago, bus } from './core'
const route = useRoute()
const router = useRouter()
const data = ref({ items: [], unread: 0 })
const open = ref(false)
async function load() {
  try {
    data.value = await api.get('/notifications', { projectId: route.params.projectId || undefined })
  } catch {
    /* 未登录等情况忽略 */
  }
}
let timer
onMounted(() => {
  load()
  timer = setInterval(load, 60000)
  bus.on('v3:remote', load)
  bus.on('v3:changed', load)
})
onBeforeUnmount(() => {
  clearInterval(timer)
  bus.off('v3:remote', load)
  bus.off('v3:changed', load)
})
watch(() => route.params.projectId, load)
watch(open, (v) => v && load())
async function go(n) {
  open.value = false
  if (!n.read_at) data.value = await api.post('/notifications/read', { ids: [n.id] })
  const base = '/projects/' + n.project_id
  if (n.target_type === 'DISCUSSION') router.push(base + '/discussions/' + n.target_id)
  else if (n.target_type === 'REQUIREMENT') router.push(base + '/requirements/' + n.target_id)
  else {
    const path = route.params.projectId === n.project_id && route.path.startsWith(base + '/') ? route.path : base + '/my'
    router.push({ path, query: { ...(path === route.path ? route.query : {}), task: n.target_id } })
  }
  load()
}
async function readAll() {
  data.value = await api.post('/notifications/read', { all: true })
  load()
}
</script>
<template>
  <el-popover v-model:visible="open" trigger="click" placement="bottom-end" :width="380" popper-class="v3-notice-pop">
    <template #reference>
      <div class="selector notice" role="button" tabindex="0" aria-label="通知" title="通知">
        <el-badge :value="data.unread" :hidden="!data.unread" :max="99">
          <el-icon :size="18"><Bell /></el-icon>
        </el-badge>
      </div>
    </template>
    <div class="head">
      <b>通知</b>
      <el-button link type="primary" :disabled="!data.unread" @click="readAll">全部标为已读</el-button>
    </div>
    <el-empty v-if="!data.items.length" description="没有通知" :image-size="60" />
    <ul class="list">
      <li v-for="n in data.items" :key="n.id" :class="{ unread: !n.read_at }" @click="go(n)">
        <div class="t">{{ n.title }}</div>
        <div v-if="n.body" class="b">{{ n.body }}</div>
        <div class="m">{{ n.actor_name ? n.actor_name + ' · ' : '' }}{{ ago(n.created_at) }}</div>
      </li>
    </ul>
  </el-popover>
</template>
<style scoped>
.notice { display: inline-flex; align-items: center; cursor: pointer; padding: 0 10px; height: 100%; }
.head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; }
.list { list-style: none; padding: 0; margin: 0; max-height: 420px; overflow: auto; }
.list li { padding: 8px 8px 8px 14px; border-radius: 6px; cursor: pointer; position: relative; }
.list li:hover { background: var(--el-fill-color-light); }
.list li.unread::before { content: ''; position: absolute; left: 4px; top: 14px; width: 6px; height: 6px; border-radius: 50%; background: var(--el-color-danger); }
.t { font-size: 13px; font-weight: 500; }
.list li:not(.unread) .t { color: var(--el-text-color-regular); font-weight: normal; }
.b { font-size: 12px; color: var(--el-text-color-secondary); margin-top: 2px; overflow: hidden; text-overflow: ellipsis; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.m { font-size: 11px; color: var(--el-text-color-placeholder); margin-top: 3px; }
</style>
