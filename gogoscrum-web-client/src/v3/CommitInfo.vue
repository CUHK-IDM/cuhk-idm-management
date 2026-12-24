<script setup>
import { computed, inject } from 'vue'
import { githubContext } from './github'
import { full } from './display'
const props = defineProps({ row: Object })
const commits = inject(githubContext, null)
const entry = computed(() => commits?.value[props.row.id])
const info = computed(() => entry.value?.commit)
const repo = computed(() => new URL(props.row.url).pathname.split('/').slice(1, 3).join('/'))
const retryTime = computed(() => {
  const seconds = Number(entry.value?.retryAfter)
  return seconds >= 60 ? full(Date.now() + seconds * 1000) : ''
})
const status = {
  UNBOUND: '关联仓库后可自动补全提交信息',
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
        :href="'https://github.com/' + repo + '/commit/' + info.sha"
        target="_blank"
        rel="noopener noreferrer"
        :title="info.sha">
        {{ repo }} <code>{{ info.sha.slice(0, 8) }}</code> ↗
      </a>
      <span v-if="info.additions != null" class="stats"
        ><b>+{{ info.additions }}</b> <b>−{{ info.deletions }}</b></span
      >
    </div>
    <div class="subject">{{ info.message || '无提交说明' }}</div>
    <div class="by">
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
