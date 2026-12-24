<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { api, useMe, useLive } from './core'
const props = defineProps({ kind: String, target: String })
const me = useMe()
const base = '/projects/' + useRoute().params.projectId + '/discussions'
const topics = ref([])
async function load() {
  topics.value = await api.get(base, { kind: props.kind, target: props.target })
}
onMounted(load)
useLive(load)
</script>
<template>
  <router-link v-if="me.can.formal || me.admin" :to="{ path: base, query: { cite: kind + '-' + target } }"
    >＋ 发起关联讨论</router-link
  >
  <el-empty v-if="!topics.length" description="暂无关联讨论" :image-size="50" />
  <router-link v-for="t in topics" :key="t.id" :to="base + '/' + t.id" class="topic">
    {{ t.title }} <small>{{ t.replies }} 条回复 · {{ t.accepted_id ? '已解决' : t.category }}</small>
  </router-link>
</template>
<style scoped>
a {
  color: var(--el-color-primary);
  font-size: 14px;
}
.topic {
  display: block;
  padding: 12px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
  overflow-wrap: anywhere;
}
.topic small {
  color: var(--el-text-color-secondary);
}
</style>
