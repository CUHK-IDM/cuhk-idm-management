<script setup>
import { computed, inject } from 'vue'
import { githubContext } from './github'
import { full } from './display'
const props = defineProps({ row: Object })
const commits = inject(githubContext, null)
const entry = computed(() => commits?.value[props.row.id])
const submitted = computed(() => props.row.submitted_commit)
const manual = computed(() => !entry.value?.commit && (submitted.value || entry.value?.state === 'UNBOUND'))
const info = computed(() => entry.value?.commit || submitted.value || (manual.value ? { message: props.row.title } : null))
const refName = computed(() => info.value?.sha || new URL(props.row.url).pathname.split('/')[4])
const repo = computed(() => new URL(props.row.url).pathname.split('/').slice(1, 3).join('/'))
const retryTime = computed(() => {
  const seconds = Number(entry.value?.retryAfter)
  return seconds >= 60 ? full(Date.now() + seconds * 1000) : ''
})
const status = {
  UNBOUND: '仅登记链接 · 未授权读取 GitHub 概览',
  PENDING: '正在补全提交信息…',
  LIMIT: 'GitHub 请求达到限额',
  MISSING: '未找到提交或没有读取权限',
  AUTH: '仓库授权待核实',
  DENIED: '暂时无法核实仓库访问权限',
  UNAVAILABLE: '暂时无法连接 GitHub'
}
</script>
<template>
  <div class="commit" v-if="info">
    <div class="head">
      <a
        :href="'https://github.com/' + repo + '/commit/' + refName"
        target="_blank"
        rel="noopener noreferrer"
        :title="refName">
        {{ repo }} <code>{{ refName.slice(0, 8) }}</code> ↗
      </a>
      <span v-if="info.additions != null" class="stats"
        ><b>+{{ info.additions }}</b> <b>−{{ info.deletions }}</b></span
      >
    </div>
    <div class="subject">{{ info.message || (manual ? '已登记链接，未提供提交摘要' : '无提交说明') }}</div>
    <div v-if="manual" class="by">成员提供 · 未经 GitHub 核验</div>
    <div v-else class="by">
      代码作者 {{ info.author || info.login || '未提供'
      }}<template v-if="info.login && info.login !== info.author"> (@{{ info.login }})</template
      ><template v-if="info.date"> · {{ full(info.date) }}</template>
    </div>
  </div>
  <small v-else class="status">
    {{ entry ? status[entry.state] : '正在检查关联仓库…' }}
    <template v-if="entry?.retry && entry.state !== 'PENDING'"
      >，系统会自动重试<span v-if="retryTime">（预计 {{ retryTime }}）</span></template
    >
  </small>
</template>
<style scoped>
.commit,
.status {
  flex-basis: 100%;
  min-width: 0;
}
.commit {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 7px;
  padding: 9px 12px;
  background: var(--el-fill-color-lighter);
  line-height: 1.55;
}
.head {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
}
.head a {
  color: var(--el-color-primary);
  font-size: 12px;
  overflow-wrap: anywhere;
}
code {
  background: var(--el-fill-color);
  border-radius: 4px;
  padding: 2px 4px;
}
.stats {
  font-family: monospace;
  white-space: nowrap;
}
.stats b:first-child {
  color: #168353;
}
.stats b:last-child {
  color: #c64742;
}
.subject {
  font-weight: 500;
  margin: 4px 0;
  color: var(--el-text-color-primary);
  overflow-wrap: anywhere;
}
.by,
.status {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
