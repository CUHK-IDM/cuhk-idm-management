<script setup>
import DeveloperPrompts from './DeveloperPrompts.vue'

const flow = [
  ['开发与提交', [
    ['核对任务', '确认范围和通过条件'],
    ['本地验证', '检查实际使用效果'],
    ['提交代码', '有关联任务时附编号'],
    ['推送分支', '触发 Actions 检查']
  ]],
  ['合并与构建', [
    ['提交 PR', '核对改动和目标分支'],
    ['检查通过', '修复失败项再继续'],
    ['合并 main', '触发正式构建'],
    ['自动打包', '产物关联本次提交']
  ]],
  ['自动上线', [
    ['触发部署', '正式构建通过后执行'],
    ['校验产物', '核对提交与包摘要'],
    ['切换版本', '更新生产服务'],
    ['验证结果', '检查正式站与版本']
  ]]
]
</script>
<template>
  <section class="deliveryFlow">
    <div class="line">
      <h3>发布流程</h3>
      <small>GitHub Actions · 自动构建与发布</small>
    </div>
    <div class="path" v-for="([title, items], i) in flow" :key="title">
      <div class="stepLabel"><b>0{{ i + 1 }}</b>{{ title }}</div>
      <div v-for="[step, note] in items" :key="step" class="step">
        <strong>{{ step }}</strong><small>{{ note }}</small>
      </div>
    </div>
    <div class="guide">
      <p>提交首行可写 <code>[任务编号] 改动摘要</code>。合并到 main 后，在仓库的 Actions 中跟踪同一提交的构建和部署记录。</p>
      <p>部署成功且正式站版本与提交一致，才算完成上线。如果只看到构建记录，请联系仓库维护人检查自动发布配置。</p>
    </div>
    <DeveloperPrompts />
  </section>
</template>
<style scoped>
.path {
  display: grid;
  grid-template-columns: minmax(135px, 0.75fr) repeat(4, minmax(0, 1fr));
  gap: 26px;
  margin: 14px 0;
  align-items: stretch;
}
.stepLabel {
  display: flex;
  align-items: center;
  gap: 10px;
  font-weight: 600;
}
.stepLabel b {
  font-size: 19px;
  color: var(--el-color-primary);
}
.step {
  position: relative;
  text-align: center;
  border-radius: 8px;
  border: 1px solid var(--el-border-color-light);
  padding: 12px 6px;
  background: var(--el-fill-color-lighter);
  display: flex;
  flex-direction: column;
  justify-content: center;
}
.step + .step:before {
  content: '→';
  position: absolute;
  left: -23px;
  top: calc(50% - 13px);
  color: var(--el-color-primary);
  font-size: 16px;
}
.step small {
  color: var(--el-text-color-regular);
  margin-top: 4px;
}
.guide {
  font-size: 13px;
  margin: 18px 0 28px;
  color: var(--el-text-color-regular);
}
.guide code {
  display: inline-block;
  max-width: 100%;
  white-space: normal;
  overflow-wrap: anywhere;
}
.guide p {
  margin: 5px 0;
}
.guide code {
  color: var(--el-color-primary-dark-2);
}
@media (max-width: 870px) {
  .path {
    grid-template-columns: 1fr;
    gap: 20px;
  }
  .step + .step:before {
    content: '↓';
    left: 50%;
    top: -25px;
  }
  .step {
    padding: 7px;
  }
}
</style>
