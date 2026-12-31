<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from './core'
const route = useRoute()
const root = '/developer/v1/personal-tokens'
const options = ref([]),
  tokens = ref([]),
  busy = ref(false),
  error = ref(false)
const secret = ref(''),
  name = ref(''),
  projects = ref([]),
  scopes = ref([]),
  hours = ref(24),
  deadline = ref(null)
const editing = ref(false),
  rotate = ref(null)
const labels = {
  'tasks:read': '查看任务',
  'progress:write': '提交进展和成果',
  'tasks:complete': '确认任务完成',
  'requirements:read': '读取需求和设计',
  'design:write': '保存设计草稿',
  'tasks:create': '批量创建任务',
  'technology:read': '读取已公示技术选型',
  'technology:write': '导入技术选型并同步给成员',
  'files:read': '读取需求附件',
  'startup:read': '读取 MissGel 百炼启动配置（含密钥）',
  'files:write': '上传附件'
}
const states = { active: '有效', expired: '已过期', revoked: '已撤销' }
const chosen = computed(() => options.value.filter((p) => projects.value.includes(p.id)))
const allowed = computed(() =>
  Object.keys(labels).filter((k) => chosen.value.length && chosen.value.every((p) => p.scopes.includes(k)))
)
const required = computed(() => {
  const deps = new Set()
  if (scopes.value.includes('technology:write')) deps.add('technology:read')
  if (scopes.value.some((s) => ['progress:write', 'tasks:create', 'tasks:complete'].includes(s))) deps.add('tasks:read')
  if (scopes.value.some((s) => ['design:write', 'tasks:create', 'files:read'].includes(s)))
    deps.add('requirements:read')
  return deps
})
function normalize(input) {
  const selected = input.filter((k) => allowed.value.includes(k))
  scopes.value = selected.filter(
    (k) => k !== 'files:write' || selected.includes('progress:write') || selected.includes('design:write')
  )
  scopes.value = [...new Set([...scopes.value, ...required.value])]
}
watch(allowed, () => normalize(scopes.value))
async function load() {
  busy.value = true
  error.value = false
  try {
    ;[options.value, tokens.value] = await Promise.all([api.get(root + '/options'), api.get(root)])
  } catch {
    error.value = true
  } finally {
    busy.value = false
  }
}
onMounted(load)
function start(t) {
  rotate.value = t
  name.value = t?.name || ''
  projects.value = (t?.projectIds || [route.params.projectId]).filter((id) => options.value.some((p) => p.id === id))
  normalize(t?.scopes || ['tasks:read'])
  hours.value = 24
  deadline.value = null
  editing.value = true
}
async function issue() {
  const expiry = hours.value ? new Date(Date.now() + hours.value * 3600000) : new Date(deadline.value)
  if (!name.value.trim() || !projects.value.length || !scopes.value.length)
    return ElMessage.warning('请填写名称并选择项目和权限')
  if (!(expiry > Date.now() && expiry.getTime() <= Date.now() + 90 * 86400000))
    return ElMessage.warning('请选择未来 90 天内的截止时间')
  busy.value = true
  try {
    const result = await api.post(root + (rotate.value ? '/' + rotate.value.tokenId + '/rotate' : ''), {
      name: name.value.trim(),
      projectIds: projects.value,
      scopes: scopes.value,
      expiresAt: expiry.toISOString()
    })
    editing.value = false
    secret.value = result.accessToken
    await load()
  } finally {
    busy.value = false
  }
}
async function remove(t) {
  if (
    !(await ElMessageBox.confirm('立即停止「' + t.name + '」的接口访问？', '撤销令牌', {
      type: 'warning',
      confirmButtonText: '撤销'
    }).then(
      () => true,
      () => false
    ))
  )
    return
  busy.value = true
  try {
    await api.del(root + '/' + t.tokenId)
    await load()
  } finally {
    busy.value = false
  }
}
async function copy() {
  try {
    await navigator.clipboard.writeText(secret.value)
    ElMessage.success('已复制，请粘贴至工具的安全凭据输入框')
  } catch {
    ElMessage.info('请选中令牌手动复制')
  }
}
const date = (s) => new Date(s).toLocaleString('zh-CN', { hour12: false })
</script>
<template>
  <div v-loading="busy" class="token-pane">
    <template v-if="secret">
      <h3>请立即保存令牌</h3>
      <p>完整值只展示这一次。请存入工具的安全凭据库，不要发送到聊天或写入代码。</p>
      <el-input :model-value="secret" readonly type="password" show-password aria-label="新令牌" />
      <div class="tools">
        <el-button type="primary" @click="copy">复制令牌</el-button
        ><el-button @click="secret = ''">已保存，关闭</el-button>
      </div>
    </template>
    <template v-else-if="editing">
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="令牌名称"
          ><el-input v-model="name" maxlength="80" placeholder="例如 本机开发工具"
        /></el-form-item>
        <el-form-item label="授权项目"
          ><el-select v-model="projects" multiple filterable placeholder="选择一个或多个项目"
            ><el-option v-for="p in options" :key="p.id" :value="p.id" :label="p.name + ' · ' + p.code" /></el-select
        ></el-form-item>
        <el-form-item label="有效期">
          <el-select v-model="hours"
            ><el-option
              v-for="[n, s] in [
                [1, '1 小时'],
                [24, '1 天'],
                [168, '7 天'],
                [720, '30 天'],
                [0, '自定义截止时间']
              ]"
              :key="n"
              :value="n"
              :label="s"
          /></el-select>
          <el-date-picker
            v-if="!hours"
            v-model="deadline"
            type="datetime"
            placeholder="本地时间 · 未来 90 天内"
            style="width: 100%; margin-top: 6px" />
        </el-form-item>
        <el-form-item label="允许操作">
          <small v-if="!allowed.length">请先选择项目</small>
          <el-checkbox-group :model-value="scopes" @change="normalize">
            <el-checkbox
              v-for="k in allowed"
              :key="k"
              :value="k"
              :disabled="
                required.has(k) ||
                (k === 'files:write' && !scopes.includes('progress:write') && !scopes.includes('design:write'))
              "
              >{{ labels[k] }}</el-checkbox
            >
          </el-checkbox-group>
        </el-form-item>
      </el-form>
      <small>仅展示所选项目共有的权限。写入会自动勾选必要的读取权限，每次操作仍会核对当前身份与分工。</small>
      <p v-if="rotate" class="warn">重新生成后旧值立即失效，请同步更新使用它的工具。</p>
      <div class="tools">
        <el-button type="primary" :loading="busy" @click="issue">{{ rotate ? '重新生成' : '生成令牌' }}</el-button
        ><el-button @click="editing = false">取消</el-button>
      </div>
    </template>
    <template v-else>
      <div class="tools">
        <b>个人访问令牌</b
        ><el-button type="primary" size="small" :disabled="!options.length" @click="start(null)">新建令牌</el-button>
      </div>
      <small>让工具按你的身份录入项目资料。使用方法见项目右上角「帮助 → 开发者手册」。</small>
      <el-button v-if="error" @click="load">加载失败，重试</el-button>
      <el-empty
        v-else-if="!tokens.length"
        :image-size="64"
        :description="options.length ? '尚未生成令牌' : '暂无可授权的项目'" />
      <section v-for="t in tokens" :key="t.tokenId">
        <div class="tools">
          <b>{{ t.name }}</b
          ><el-tag :type="t.state === 'active' ? 'success' : 'info'">{{ states[t.state] }}</el-tag>
        </div>
        <small
          >{{ t.prefix }}… · 到期 {{ date(t.expiresAt) }}<br />最近使用　{{
            t.lastUsedAt ? date(t.lastUsedAt) : '尚未使用'
          }}<br />{{ t.projectIds.map((id) => options.find((p) => p.id === id)?.name || '原项目').join('、') }}<br />{{
            t.scopes.map((s) => labels[s]).join(' · ')
          }}</small
        >
        <div v-if="t.state !== 'revoked'" class="tools">
          <el-button type="primary" link @click="start(t)">重新生成</el-button
          ><el-button type="danger" link @click="remove(t)">撤销</el-button>
        </div>
      </section>
    </template>
  </div>
</template>
<style scoped>
.token-pane {
  max-height: 60vh;
  overflow: auto;
  padding: 0 10px 8px;
  overflow-wrap: anywhere;
  line-height: 1.6;
}
.tools {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin: 10px 0;
}
section {
  border-top: 1px solid var(--el-border-color);
  margin-top: 14px;
}
small {
  color: var(--el-text-color-secondary);
  display: block;
}
.warn {
  color: var(--el-color-danger);
}
</style>
