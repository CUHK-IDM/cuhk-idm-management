<script setup>
import { ref, computed, watch, onBeforeUnmount } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, useLive, useMe } from './core'
import { projectPrompts } from './projectPrompts'
const route = useRoute(),
  me = useMe(),
  items = ref([]),
  selected = ref(''),
  manual = ref(false)
const repositories = ref([]), repo = ref(''), projectCode = ref(''), scenario = ref('local'), number = ref('')
const templates = computed(() => projectPrompts(repo.value, projectCode.value, route.params.projectId, !!me.value.can.developer))
const projectText = computed(() => templates.value[scenario.value])
const labels = { local: '本地启动', production: '正式上线' }
watch(() => templates.value.production, (allowed) => {
  if (!allowed && scenario.value === 'production') scenario.value = 'local'
})
watch([repo, scenario], () => { fallback.value = ''; manual.value = false })
const fallback = ref('')
const usage = {
  design: '填入需求编号，复制后补充约束与设计材料。工具会保存草稿，请回需求详情核对。',
  plan: '填入需求编号，补充分工与截止日期。工具会按已归档设计直接创建并分派任务。',
  progress: '填入任务编号，再说明要查询、登记进展、标记哪个计划节点或确认整项完成。请核对回执状态。'
}
const target = computed(() => selected.value === 'progress' ? '任务编号' : '需求编号')
const objectCode = computed(() => number.value.trim().toUpperCase())
const valid = computed(() => {
  if (!objectCode.value) return true
  const [prefix, seq, extra] = objectCode.value.split('-')
  return prefix === projectCode.value && extra === undefined && (selected.value === 'progress' ? /^T?[1-9]\d*$/ : /^R?[1-9]\d*$/).test(seq)
})
watch(selected, () => (number.value = ''))
let request = 0
const current = computed(() => items.value.find((x) => x.id === selected.value) || items.value[0])
const prompt = computed(() => {
  const text = current.value?.prompt.replaceAll('{BASE}', location.origin + '/api/developer/v1') || ''
  return valid.value && objectCode.value ? text.replaceAll('{' + target.value + '}', objectCode.value) : text
})
async function load() {
  const id = ++request
  try {
    const result = await api.get('/projects/' + route.params.projectId + '/help-scope')
    if (id !== request) return
    repositories.value = result.codeRepositories || []
    projectCode.value = result.projectCode || ''
    if (!repositories.value.includes(repo.value)) repo.value = repositories.value[0] || ''
    items.value = result.developer || []
    if (!items.value.some((x) => x.id === selected.value)) selected.value = items.value[0]?.id || ''
  } catch {
    if (id === request) clear()
  }
}
function clear() {
  items.value = []
  repositories.value = []
  projectCode.value = repo.value = number.value = fallback.value = ''
  manual.value = false
}
watch(
  [() => route.params.projectId, () => me.value.userId, () => me.value.roles.join(','), () => me.value.restricted],
  () => {
    clear()
    load()
  },
  { immediate: true }
)
useLive(load)
onBeforeUnmount(() => request++)
const meetingPrompt = computed(() =>
  '请使用 $management-events 将存放在【替换为文件或目录】的会议纪要整理并同步到【' +
  (projectCode.value || route.params.projectId) + '】项目。通过 ' + location.origin +
  '/meeting-import 使用本人已登录的网页，核对项目编号 ' + route.params.projectId +
  '，查重后按场次归档纪要原件及对应附件，已登记的会议只补传缺少的文件，返回事件编号与知识库目录。'
)
async function copyMeeting() {
  try {
    await navigator.clipboard.writeText(meetingPrompt.value)
    ElMessage.success('已复制会议同步提示词，请替换材料位置')
  } catch {
    fallback.value = meetingPrompt.value
    manual.value = true
  }
}
async function copyProject() {
  const before = projectText.value
  await load()
  if (!projectCode.value || !before || before !== projectText.value) return ElMessage.warning('项目或仓库已变化，请重新选择')
  try {
    await navigator.clipboard.writeText(before)
    ElMessage.success('已复制' + labels[scenario.value] + '提示词')
  } catch {
    fallback.value = before
    manual.value = true
  }
}
async function copy() {
  const before = prompt.value
  await load()
  if (!valid.value || prompt.value !== before || !prompt.value) return ElMessage.warning('权限已变更，请重新选择')
  try {
    await navigator.clipboard.writeText(prompt.value)
    ElMessage.success(objectCode.value ? '已复制，接口已填入 ' + objectCode.value : '已复制，使用前请填写编号和工作要求')
  } catch {
    fallback.value = prompt.value
    manual.value = true
  }
}
</script>
<template>
  <section v-if="projectCode" class="code-prompts dev-prompts-box">
    <div class="line">
      <h3>Codex 项目提示词</h3>
      <el-button type="primary" @click="copyProject">复制{{ labels[scenario] }}提示词</el-button>
    </div>
    <el-radio-group v-model="scenario" aria-label="代码操作">
      <el-radio-button value="local">本地配置与启动</el-radio-button>
      <el-radio-button v-if="templates.production" value="production">提交与正式上线</el-radio-button>
    </el-radio-group>
    <el-select v-if="repositories.length > 1" v-model="repo" aria-label="选择代码仓库">
      <el-option v-for="name in repositories" :key="name" :value="name" />
    </el-select>
    <p v-else>{{ repo || '以本地工作区的 Git 远程地址为准' }}</p>
    <p v-if="scenario === 'local'" class="summary"><b>本地启动</b>　让 Codex 安装依赖、运行项目并返回访问地址。打开项目工作区后复制粘贴即可，仅在本机运行。</p>
    <p v-else class="summary"><b>提交并上线</b>　验证本次修改、推送代码、合并分支并发布到正式站。先核对仓库和改动范围，再交给有权限的开发工具。合入 main 后由 GitHub Actions 自动构建和发布。</p>
    <p v-if="scenario === 'local' && projectCode === 'MGL' && me.can.formal" class="hint">
      优先复用本机配置。已登录时可从知识库
      <a :href="'/api/projects/' + route.params.projectId + '/knowledge/startup/bailian'" download="MissGEL.env">下载百炼配置</a>，无需令牌。
      <span v-if="me.can.developer">命令行可使用个人设置中授权的启动令牌。</span>请勿将配置粘贴到对话。
      正式站从知识库「05 部署运维」同步 MissGEL.env。请项目经理或管理员在文件旁选择「替换配置」。本机已有配置仍会保留。
    </p>
    <details :key="scenario"><summary>查看完整提示词</summary><pre>{{ projectText }}</pre></details>
  </section>
  <section v-if="me.can.formal" class="meeting-prompt dev-prompts-box">
    <div class="line">
      <h3>会议纪要同步</h3>
      <div>
        <el-button @click="$router.push({name:'MeetingImport',query:{project:route.params.projectId}})">打开录入页</el-button>
        <el-button type="primary" @click="copyMeeting">复制会议同步提示词</el-button>
      </div>
    </div>
    <p class="summary">同步会议、培训和评审，原件按日期和主题归档到知识库。复制后替换材料位置即可，无需额外授权。</p>
    <details><summary>查看提示词</summary><pre>{{ meetingPrompt }}</pre></details>
  </section>
  <section v-if="current && me.can.developer" class="dev-prompts dev-prompts-box">
    <div class="line">
      <h3>自动录入提示词</h3>
      <el-button type="primary" :disabled="!valid" @click="copy">复制提示词</el-button>
    </div>
    <el-radio-group v-model="selected" aria-label="自动录入场景">
      <el-radio-button v-for="item in items" :key="item.id" :value="item.id">{{ item.title }}</el-radio-button>
    </el-radio-group>
    <p class="summary"><b>用途与用法</b>　{{ current.purpose }}<br>{{ usage[current.id] }}</p>
    <el-input v-model="number" :aria-label="target" clearable maxlength="48" :placeholder="'选填' + target + '，如 ' + projectCode + (selected === 'progress' ? '-T13' : '-12') + '，复制时自动填入接口地址'" />
    <p v-if="!valid" role="alert">请填写当前项目的完整{{ target }}。</p>
    <small>在头像菜单的个人设置中生成令牌，交给工具的安全凭据组件。不要将令牌粘贴到对话中。</small>
    <details :key="selected">
      <summary>查看完整提示词</summary>
      <pre>{{ prompt }}</pre>
    </details>
  </section>
    <el-dialog v-model="manual" title="请手动复制提示词" append-to-body width="min(700px,94vw)"
      ><el-input type="textarea" :model-value="fallback" :rows="14" readonly
    /></el-dialog>
</template>
<style scoped>
.dev-prompts-box .summary { background:var(--el-fill-color-light);border-inline-start:3px solid var(--el-color-primary);padding:10px 14px;line-height:1.8;border-radius:5px;overflow-wrap:anywhere }
.dev-prompts-box {
  border: 1px solid var(--el-border-color);
  border-radius: 12px;
  padding: 16px;
  margin: 18px 0;
}
.dev-prompts-box p {
  margin: 12px 0 4px;
}
.dev-prompts-box summary {
  cursor: pointer;
  color: var(--el-color-primary);
  margin-top: 8px;
}
.dev-prompts-box pre {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.75;
  font-family: inherit;
}
.dev-prompts-box .line {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  margin-bottom: 12px;
}
</style>
