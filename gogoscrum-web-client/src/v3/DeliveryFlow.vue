<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import DeveloperPrompts from './DeveloperPrompts.vue'
import { aiText, defaultPrompt } from './resources'
import { useRoute } from 'vue-router'
import { missgelDevelopment, missgelProduction } from './projectPrompts'
const route = useRoute()
const automatic = computed(() => missgelProduction(route.params.projectId))
const templateBody = computed(() => automatic.value ? missgelDevelopment : defaultPrompt)
const flow = computed(() => [
  [
    '开发与提交',
    [
      ['领取任务', '核对任务号、通过条件'],
      ['本地验证', '隔离测试，检查改动'],
      automatic.value ? ['推送分支', '有关联任务时附编号'] : ['推送 develop', '首行写唯一任务编号'],
      ['自动构建', 'CI 回归、打包与回退测试']
    ]
  ],
  ...(automatic.value ? [
    ['合并与构建', [
      ['提交 PR', '核对全部变更与目标 main'],
      ['等待检查', '本次 PR 的 CI 通过'],
      ['成员合并', '使用自己的 Write 权限'],
      ['构建正式包', '校验 main 最新提交']
    ]],
    ['自动上线', [
      ['触发生产发布', 'MissGel production'],
      ['校验与切换', '核对版本和包摘要'],
      ['验证正式站', '登录页、访问控制与版本'],
      ['确认结果', '切换验证失败自动回退']
    ]]
  ] : [
  [
    '合并与备份',
    [
      ['提交 PR', 'develop → main'],
      ['合并 main', '检查通过后合并'],
      ['生成正式包', 'main 推送构建通过'],
      ['发布前核对', '完整 SHA、备份及迁移兼容性']
    ]
  ],
  [
    '生产发布',
    [
      ['人工发起', 'main · release'],
      ['负责人逐次审批', 'production'],
      ['部署校验', '核对包与线上版本'],
      ['切换与验证', 'API、双端及健康检查']
    ]
  ]
  ])
])
const props = defineProps({ data: Object, edit: Boolean })
const emit = defineEmits(['update'])
const editing = ref(false),
  body = ref('')
function open() {
  body.value = props.data.promptBody || templateBody.value
  editing.value = true
}
function apply() {
  emit('update', body.value.trim() === templateBody.value ? '' : body.value.trim())
  editing.value = false
}
const prompt = computed(() => aiText(props.data, '', '', '', automatic.value)),
  fallback = ref(false)
async function copy() {
  try {
    await navigator.clipboard.writeText(prompt.value)
    ElMessage.success('已复制开发提示词模板')
  } catch {
    fallback.value = true
  }
}
</script>
<template>
  <section class="deliveryFlow">
    <div class="line">
      <h3>{{ automatic ? 'MissGel 正式发布流程' : 'Management 标准发布流程' }}</h3>
      <small>GitHub Actions · {{ automatic ? '合并 main 后自动上线' : '自动构建，人工发布' }}</small>
    </div>
    <div class="path" v-for="([title, items], i) in flow" :key="title">
      <div class="stepLabel">
        <b>0{{ i + 1 }}</b
        >{{ title }}
      </div>
      <div v-for="([key, note], j) in items" :key="key" class="step" :class="{ manual: !automatic && i === 2 && j === 1 }">
        <strong>{{ key }}</strong
        ><small>{{ note }}</small>
      </div>
    </div>
    <div v-if="automatic" class="guide">
      <p>有关联任务时在首行带上编号，如 <code>[MGL-T12] 调整工作台布局</code>。实名名册功能按常规流程发布。正式站登录后从服务器读取姓名。</p>
      <p>有 Write 权限的成员可合并已通过检查的 PR，无需管理员审批。先核对 PR 中的全部改动，再合并到 main。</p>
      <p>在 GitHub Actions 查看 MissGel production 结果，核对 <a href="https://dashboard.missgel.net/" target="_blank" rel="noopener">正式站</a> 登录页与响应头 X-MissGel-Revision。独立测试站只用于静态预览。</p>
    </div>
    <div v-else class="guide">
      <p><strong>提交首行</strong> <code>[MALL-T24] 修复甘特图跨日缩放偏移</code> 使用任务详情中的真实前缀。</p>
      <p>
        开发分支和正式分支的推送及目标为这两个分支的 PR 均会触发检查。失败时先修复重试。只有成功的 main
        推送构建可用于生产发布。
      </p>
      <p>
        发布人核实可恢复备份和迁移兼容性，在 Management production 选择 main、release，填写最新 40 位 SHA。check
        只预检。审批等待或被拒绝时不会上线。
      </p>
      <p>
        通过审批后校验产物与版本，先重启并验证 API，再切换静态页面。核对
        /login、/admin/、/api/health。切换失败尝试恢复旧应用，数据库与上传文件需单独核对。
      </p>
    </div>
    <DeveloperPrompts />
    <div class="line">
      <h3>AI 开发提示词</h3>
      <div class="actions">
        <el-button v-if="edit" @click="open">编辑提示词</el-button
        ><el-button type="primary" @click="copy">复制模板</el-button>
      </div>
    </div>
    <small>此处展示当前环境的模板。任务详情使用生产环境已公示的版本，自动带入任务编号、标题和描述。</small>
    <pre class="copy">{{ prompt }}</pre>
    <el-dialog
      v-model="editing"
      title="编辑 AI 开发提示词"
      width="min(780px,96vw)"
      top="6vh"
      :close-on-click-modal="false">
      <p v-if="automatic">编辑 MissGel 开发要求，复制时会附上任务信息、技术环境和发布流程。</p>
      <p v-else>编辑当前环境的开发要求。任务信息、技术环境、提交格式和审批边界会自动附加。请勿填写凭据或敏感数据。</p>
      <el-input v-model="body" type="textarea" :rows="14" aria-label="项目开发要求" maxlength="4000" show-word-limit />
      <template #footer
        ><div class="line">
          <el-button link @click="body = templateBody">恢复默认模板</el-button>
          <div class="actions">
            <el-button @click="editing = false">取消</el-button
            ><el-button type="primary" :disabled="!body.trim()" @click="apply">应用到草稿</el-button>
          </div>
        </div></template
      ></el-dialog
    >
    <el-dialog v-model="fallback" title="手动复制提示词" width="min(640px,94vw)"
      ><el-input :model-value="prompt" type="textarea" readonly :rows="12" @focus="(e) => e.target.select()"
    /></el-dialog>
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
.manual {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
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
