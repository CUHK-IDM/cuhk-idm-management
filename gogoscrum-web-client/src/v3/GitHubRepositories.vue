<script setup>
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, changed } from './core'
const root = '/projects/' + useRoute().params.projectId + '/github'
const path = root + '/repositories'
const refsPath = root + '/repository-references'
const pending = ref([])
const visible = ref(false),
  repositories = ref([]),
  name = ref(''),
  busy = ref(false)
const selected = ref(null),
  branch = ref('develop'),
  poll = ref(false),
  secret = ref('')
const endpoint = location.origin + '/api/hooks/github/'
function clearSelection() {
  selected.value = null
  secret.value = ''
}
function edit(repo) {
  selected.value = repo
  branch.value = repo.branch || 'develop'
  poll.value = !!Number(repo.polling)
  secret.value = ''
}
async function updateFeed(mode) {
  const repo = selected.value
  const url = path + '/' + repo.id
  busy.value = true
  try {
    if (mode === 'pause') {
      await api.del(url + '/feed', { revision: repo.revision })
      selected.value = null
      ElMessage.success('已停止接收和拉取新提交')
    } else if (mode === 'backfill') {
      const result = await api.post(url + '/backfill')
      ElMessage.success('新增 ' + result.added + ' 条提交，已进入后台队列')
    } else {
      const result = await api.put(url + '/feed', {
        branch: branch.value.trim(),
        polling: poll.value,
        revision: repo.revision
      })
      secret.value = result.secret
    }
    await open()
    if (selected.value) selected.value = repositories.value.find((r) => r.id === repo.id)
  } finally {
    busy.value = false
  }
}
async function refresh() {
  const [active, references] = await Promise.all([api.get(path), api.get(refsPath)])
  repositories.value = active
  pending.value = references
}
async function register(remove) {
  if (busy.value) return
  busy.value = true
  try {
    if (remove) await api.del(refsPath, { repository: remove })
    else {
      await api.post(refsPath, { repository: name.value.trim() })
      name.value = ''
    }
    changed()
    await refresh()
    ElMessage.success(remove ? '已移除地址' : '已登记地址，授权前不会采集提交')
  } finally {
    busy.value = false
  }
}
async function open() {
  await refresh()
  visible.value = true
}
async function save(id, retry = false, reference = null) {
  if (busy.value) return
  busy.value = true
  try {
    if (!id) {
      await api.post(path, { repository: reference || name.value.trim() })
      name.value = ''
    } else if (retry) await api.post(path + '/' + id + '/retry')
    else await api.del(path + '/' + id)
    changed()
    await refresh()
    ElMessage.success(
      retry ? '已安排重试失败的提交' : id ? '已解除关联，成果链接仍保留' : '已关联，正在后台补全已有提交'
    )
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-button @click="open" icon="Connection">关联 GitHub 仓库</el-button>
  <el-dialog
    v-model="visible"
    @closed="clearSelection"
    title="关联 GitHub 仓库"
    width="min(760px, 94vw)"
    append-to-body>
    <p>关联后自动补全已有成果链接。按分支采集新提交需单独开启，请先在「项目设置 → 成员与小组」绑定作者账号。</p>
    <div class="repo">
      <el-input
        v-model="name"
        placeholder="owner/repo 或 GitHub HTTPS 克隆地址"
        maxlength="180"
        clearable
        @keyup.enter="name.trim() && save()" />
      <el-button type="primary" :disabled="!name.trim()" :loading="busy" @click="save()">关联</el-button>
      <el-button :disabled="!name.trim() || busy" @click="register()">仅登记地址</el-button>
    </div>
    <p>私有仓库可先登记地址，仅项目管理人员可见。为服务器上的 GitHub App 授予该仓库只读权限后，点击验证关联。</p>
    <div v-for="repo in pending" :key="repo" class="repo entry">
      <div class="name">
        <strong>{{ repo }}</strong><br />
        <small>待授权 · 仅登记地址，未读取提交</small>
      </div>
      <el-button type="primary" :loading="busy" @click="save(null, false, repo)">验证关联</el-button>
      <el-button link type="danger" :disabled="busy" @click="register(repo)">移除地址</el-button>
    </div>
    <div v-for="repo in repositories" :key="repo.id" class="repo entry">
      <div class="name">
        <strong>{{ repo.repo }}</strong
        ><br />
        <small>{{ repo.is_private ? '私有或内部' : '公开' }} · {{ repo.app ? 'GitHub App' : '免密读取' }}</small>
      </div>
      <el-button type="primary" class="feed-settings" size="small" :disabled="busy" @click="edit(repo)">{{
        repo.branch ? '采集设置 · ' + repo.branch : '开启采集'
      }}</el-button>
      <el-button link type="primary" :disabled="busy" @click="save(repo.id, true)">重试失败项</el-button>
      <el-popconfirm
        title="解除后将移除提交缓存，保留原成果链接。确认解除？"
        width="250"
        confirm-button-text="解除"
        cancel-button-text="取消"
        @confirm="save(repo.id)">
        <template #reference><el-button link type="danger" :disabled="busy">解除关联</el-button></template>
      </el-popconfirm>
    </div>
    <div v-if="selected" class="feed">
      <strong>{{ selected.repo }} · 自动采集</strong>
      <p>只采集指定分支。可使用 GitHub Webhook，或启用定时拉取。本地地址无法接收来自公网的推送。</p>
      <div class="repo">
        <el-input v-model="branch" placeholder="分支名称" maxlength="160" />
        <el-checkbox v-model="poll">每 15 分钟拉取新增提交</el-checkbox>
      </div>
      <p v-if="selected.branch">
        上次推送 {{ selected.last_event || '暂无' }} · 上次拉取 {{ selected.last_poll || '暂无' }}
        <span v-if="selected.last_error">
          ·
          {{
            selected.last_error === 'CHECK_HISTORY'
              ? '分支历史已变化或超过 100 条，请核对缺口'
              : '拉取失败，将自动重试 · ' + selected.last_error
          }}</span
        >
      </p>
      <p>
        初次拉取只记录起点。补采会处理当前已保存分支最近 20
        条提交，匹配成功后会登记到任务。重新保存会重置密钥和拉取起点。
      </p>
      <el-button type="primary" :loading="busy" :disabled="!branch.trim()" @click="updateFeed('save')">{{
        selected.branch ? '保存并重置密钥' : '保存采集设置'
      }}</el-button>
      <template v-if="selected.branch">
        <el-button :disabled="busy" @click="updateFeed('backfill')">补采最近 20 条</el-button>
        <el-button text type="danger" :disabled="busy" @click="updateFeed('pause')">停止采集</el-button>
        <p>Webhook · application/json · 仅 push 事件</p>
        <el-input readonly :model-value="endpoint + selected.id" aria-label="Webhook 地址" />
        <template v-if="secret">
          <p>Secret 只在本次显示，请妥善保存。仅使用定时拉取时无需复制。</p>
          <el-input readonly type="password" show-password :model-value="secret" aria-label="Webhook 密钥" />
        </template>
      </template>
    </div>
    <p>公开仓库可直接关联。私有仓库需先在服务端配置 GitHub App 和成员身份，只有通过仓库权限检查的成员能查看摘要。</p>
  </el-dialog>
</template>
<style scoped>
.feed-settings.el-button--primary { color: #fff; background: #00796c !important; border-color: #00796c; }
.feed-settings.el-button--primary:hover { background: #006458 !important; }
p,
small {
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.repo {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 16px 0;
}
.entry {
  border-top: 1px solid var(--el-border-color-lighter);
  padding-top: 14px;
  flex-wrap: wrap;
}
.feed {
  border: 1px solid var(--el-border-color);
  padding: 16px;
  border-radius: 8px;
}
.name {
  flex: 1;
  min-width: 115px;
  overflow-wrap: anywhere;
}
</style>
