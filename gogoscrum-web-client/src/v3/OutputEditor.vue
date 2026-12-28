<script setup>
import { githubKind, kinds, safeUrl } from './outputs'
const items = defineModel({ type: Array, required: true })
defineProps({ max: { type: Number, default: 10 } })
</script>
<template>
  <div class="outputs">
    <div v-for="(row, i) in items" :key="i" class="item">
      <el-input
        v-model.trim="row.url"
        maxlength="500"
        placeholder="粘贴 GitHub 提交、PR、演示或文档链接"
        aria-label="成果链接"
        clearable />
      <el-tag v-if="githubKind(row.url)">{{ kinds[githubKind(row.url)] }}</el-tag>
      <el-select v-else v-model="row.kind" aria-label="成果类型">
        <el-option v-for="k in ['OTHER', 'DEMO', 'DOC', 'DESIGN']" :key="k" :value="k" :label="kinds[k]" />
      </el-select>
      <el-input v-model="row.title" maxlength="120" placeholder="成果名称（选填）" aria-label="成果名称" />
      <el-button link type="danger" @click="items.splice(i, 1)">移除</el-button>
      <small v-if="row.url && !safeUrl(row.url)">请填写有效的网页地址</small>
    </div>
    <el-button
      type="primary"
      icon="Plus"
      link
      :disabled="items.length >= max"
      @click="items.push({ url: '', title: '', kind: 'OTHER' })"
      >添加成果链接</el-button
    >
    <span>首次录入人即完成人。未授权仓库可在成果名称填写简要说明，链接和说明对项目成员可见。</span>
  </div>
</template>
<style scoped>
.outputs {
  width: 100%;
  container-type: inline-size;
}
.item {
  display: grid;
  align-items: center;
  gap: 8px;
  grid-template-columns: minmax(130px, 1.6fr) 112px minmax(90px, 1fr) auto;
  margin-bottom: 8px;
}
.outputs > span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-left: 8px;
}
.item small {
  grid-column: 1/-1;
  color: var(--el-color-danger);
}
@container (max-width:580px) {
  .item {
    grid-template-columns: 110px 1fr auto;
  }
  .item > :first-child {
    grid-column: 1/-1;
  }
}
</style>
