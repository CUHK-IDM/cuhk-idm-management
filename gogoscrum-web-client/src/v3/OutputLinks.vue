<script setup>
import { safeUrl, kinds, githubKind, evidenceStatus } from './outputs'
import { ElMessage } from 'element-plus'
async function copyLink(url) {
  try {
    await navigator.clipboard.writeText(url)
    ElMessage.success('链接已复制')
  } catch {
    ElMessage.warning('请选择链接并使用浏览器复制')
  }
}
import CommitInfo from './CommitInfo.vue'
import { full } from './display'
defineProps({ rows: Array, details: Boolean, hideAuthor: Boolean })
</script>
<template>
  <div v-for="o in rows" :key="o.id" class="output">
    <span v-if="o.restricted">已登记 · 内容受限</span>
    <template v-else>
      <el-tag size="small" effect="plain">{{ kinds[githubKind(o.url) || o.kind] }}</el-tag>
      <a v-if="safeUrl(o.url)" :href="safeUrl(o.url)" target="_blank" rel="noopener noreferrer" :title="o.url"
        >{{ o.title || o.url }} ↗</a
      >
      <span v-else>{{ o.url }}</span>
      <el-link v-if="safeUrl(o.url)" type="primary" @click="copyLink(o.url)">复制链接</el-link>
    </template>
    <small v-if="!hideAuthor"
      >完成人 {{ o.author_name
      }}<template v-if="details">
        · {{ full(o.created_at) }} · {{ o.milestone_name || '未绑定节点' }} ·
        {{ o.round_no ? '第 ' + o.round_no + ' 轮 · ' : '' }}{{ evidenceStatus(o) }}</template
      ></small
    >
    <CommitInfo v-if="githubKind(o.url) === 'COMMIT'" :row="o" />
  </div>
</template>
<style scoped>
.output {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  padding: 7px 0;
  line-height: 1.6;
  font-size: 13px;
  overflow-wrap: anywhere;
  min-width: 0;
}
.output a {
  color: var(--el-color-primary);
  min-width: 0;
}
.output small {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
