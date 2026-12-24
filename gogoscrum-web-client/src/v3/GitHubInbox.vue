<script setup>
import { ref, computed, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, useLive, useMe, full, codeLabel, changed } from './core'
const router = useRouter(),
  route = useRoute(),
  me = useMe()
const github = '/projects/' + route.params.projectId + '/github'
const path = github + '/captures'
const ownRequest = computed(() => data.value.requests?.find(r => r.user_id === me.value.userId))
async function identity(action, row) {
  const confirm = action === 'approve' ? '已核实 ' + row.nickname + ' 是 @' + row.login + ' 的本人？确认后该账号的提交将按此成员归属。'
    : action === 'claim' ? '申请将 @' + row.commit.login + ' 绑定到你在本项目的账号？项目经理核实后，会自动重新匹配该作者的提交。'
    : '确定取消这条绑定申请？'
  if (!await ElMessageBox.confirm(confirm, '核实 GitHub 账号').then(() => true, () => false)) return
  busy.value = true
  try {
    if (action === 'claim') await api.post(path + '/' + row.id + '/claim')
    else if (action === 'approve') await api.put(github + '/identities/' + row.user_id, { login: row.login, requestId: row.id })
    else await api.del(github + '/requests/' + row.id)
    ElMessage.success(action === 'approve' ? '已绑定，后台将重新匹配提交' : action === 'claim' ? '已提交账号认领申请' : '已取消申请')
    changed()
    await load()
  } finally {
    busy.value = false
  }
}
const manage = ref(false),
  filter = ref('ALL'),
  term = ref(''),
  busy = ref(false),
  loading = ref(false)
const data = ref({ items: [], tasks: [] }),
  selected = ref(null),
  target = ref(''),
  reason = ref('')
const checked = ref([])
function selectPending(items) {
  checked.value = items.filter((x) => x.state === 'PENDING')
}
const canManage = computed(() => me.value.can.manageSettings || me.value.roles.includes('LEAD'))
const labels = {
  RESTRICTED: '暂不可读',
  PENDING: '待关联',
  LINKED: '已关联',
  EXISTING: '已登记',
  IGNORED: '已忽略',
  UNKNOWN: '作者待核实',
  QUEUED: '待补全'
}
const sources = { PUSH: 'Webhook', POLL: '定时拉取', BACKFILL: '手动补采' }
const rows = computed(() =>
  data.value.items.filter(
    (row) =>
      (filter.value === 'ALL' || filter.value === row.state) &&
      [
        row.sha,
        row.repo,
        row.commit?.message,
        row.commit?.login,
        row.author_name,
        row.task_name,
        codeLabel(row.task_code)
      ]
        .join(' ')
        .toLowerCase()
        .includes(term.value.toLowerCase().trim())
  )
)
let version = 0
async function load() {
  const seq = ++version
  loading.value = true
  try {
    const result = await api.get(path, { manage: manage.value, unbound: true })
    if (seq === version) data.value = result
  } catch {
    if (seq === version) data.value = { items: [], tasks: [] }
  } finally {
    if (seq === version) loading.value = false
  }
}
watch(manage, () => {
  data.value = { items: [], tasks: [], projectUnlinkedCount: data.value.projectUnlinkedCount }
  filter.value = 'ALL'
  selected.value = null
  load()
})
useLive(load)
load()
function choose(row) {
  selected.value = row
  target.value = ''
  reason.value = ''
}
async function update(row, action) {
  busy.value = true
  try {
    const batch = row.batch || [row]
    let done = 0
    try {
      for (const entry of batch) {
        await api.post(path + '/' + entry.id, {
          action,
          revision: entry.revision,
          taskId: action === 'LINK' ? target.value : null,
          reason: reason.value
        })
        done++
      }
      ElMessage.success(action === 'LINK' ? '已同步到任务成果和时间轴' : '已更新')
    } catch {
      if (batch.length > 1) ElMessage.warning('已完成 ' + done + ' / ' + batch.length + ' 条，剩余提交请核对后重新选择')
    }
    selected.value = null
    changed()
    await load()
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <section class="claims">
    <div v-for="r in data.requests" :key="r.id" class="claim">
      <span>{{ r.nickname }} 申请认领 @{{ r.login }} · {{ full(r.created_at) }}</span>
      <el-button v-if="me.can.manageSettings" type="primary" :disabled="busy" @click="identity('approve', r)">核实并绑定</el-button>
      <span v-else>等待项目经理核实</span>
      <el-button :disabled="busy" @click="identity('dismiss', r)">{{ r.user_id === me.userId ? '撤回申请' : '驳回申请' }}</el-button>
    </div>
    <div class="delivery-tools">
      <el-radio-group v-if="canManage" v-model="manage">
        <el-radio-button :value="false">我的提交和未认领账号</el-radio-button>
        <el-radio-button :value="true" class="project-captures">
          <span>{{ me.can.manageSettings ? '项目提交' : '本组已关联' }}</span>
          <sup
            v-if="me.can.manageSettings && data.projectUnlinkedCount > 0"
            class="unlinked-count"
            :title="`${data.projectUnlinkedCount} 条提交未关联账号或任务`"
            :aria-label="`${data.projectUnlinkedCount} 条提交未关联账号或任务`"
          >{{ data.projectUnlinkedCount }}</sup>
        </el-radio-button>
      </el-radio-group>
      <el-select v-model="filter" aria-label="关联状态">
        <el-option label="全部状态" value="ALL" />
        <el-option
          v-for="(name, key) in labels"
          :key="key"
          :label="name + ' · ' + data.items.filter((o) => o.state === key).length"
          :value="key" />
      </el-select>
      <el-input v-model="term" placeholder="提交说明、SHA、成员或任务" clearable />
      <el-button v-if="!manage && checked.length" type="primary" @click="choose({ batch: checked.slice() })"
        >批量关联（{{ checked.length }}）</el-button
      >
      <el-button icon="Refresh" @click="load">刷新</el-button>
    </div>
    <p v-if="data.bound === false && !manage">
      找到自己的提交，申请认领 GitHub 账号。项目经理核实一次后，系统会重新匹配该账号的提交。也可请项目经理在项目设置中直接绑定。
    </p>
    <p v-else>在提交首行写明任务编号，如 [MALL-T24]。未匹配到任务时，可自行关联。这里只显示有权读取的提交。</p>
    <p v-if="data.unavailable">部分仓库暂时无法核实读取权限，相关未认领提交已隐藏，请稍后刷新。</p>
    <el-table v-loading="loading" :data="rows" empty-text="暂无匹配的提交" @selection-change="selectPending">
      <el-table-column v-if="!manage" type="selection" width="45" :selectable="(row) => row.state === 'PENDING'" />
      <el-table-column label="提交" min-width="270">
        <template #default="{ row }">
          <a
            v-if="row.sha"
            :href="'https://github.com/' + row.repo + '/commit/' + row.sha"
            target="_blank"
            rel="noopener noreferrer"
            >{{ row.repo }} · {{ row.sha.slice(0, 8) }} ↗</a
          >
          <div v-if="row.sha">{{ row.commit?.message || '正在获取提交信息' }}</div>
          <small v-if="row.sha"
            >{{ row.branch }} · {{ sources[row.source] }} · {{ full(row.commit?.date || row.created_at) }}</small
          >
        </template>
      </el-table-column>
      <el-table-column label="提交作者" min-width="120"
        ><template #default="{ row }"
          >{{ row.author_name || '—' }}
          <div v-if="row.commit?.login">@{{ row.commit.login }}</div></template
        ></el-table-column
      >
      <el-table-column label="状态 / 关联任务" min-width="220"
        ><template #default="{ row }">
          <el-tag :type="row.state === 'LINKED' ? 'success' : row.state === 'PENDING' ? 'warning' : 'info'">{{
            labels[row.state]
          }}</el-tag>
          <div v-if="row.issue_id">
            <el-link type="primary" @click="router.push({ name: 'Tasks', query: { task: row.issue_id } })"
              >{{ codeLabel(row.task_code) }} · {{ row.task_name }}</el-link
            >
          </div>
          <p v-if="row.state !== 'IGNORED'">
            {{
              row.reason ||
              (row.state === 'QUEUED' && row.lookup_state && row.lookup_state !== 'PENDING'
                ? '后台处理 · ' + row.lookup_state
                : '')
            }}
          </p>
        </template></el-table-column
      >
      <el-table-column label="操作" width="160">
        <template #default="{ row }">
          <template v-if="row.state === 'UNKNOWN' && !manage">
            <el-button v-if="!data.bound && !ownRequest && row.commit?.login && row.commit?.authorId" type="primary" link :disabled="busy" @click="identity('claim', row)">申请认领账号</el-button>
            <small v-else-if="!row.commit?.authorId || !row.commit?.login">缺少 GitHub 作者，请手动登记成果链接</small>
            <small v-else>{{ ownRequest?.login === row.commit.login ? '等待核实' : '作者账号未绑定' }}</small>
          </template>
          <template v-if="row.state === 'PENDING' && !manage">
            <el-button type="primary" link @click="choose(row)">关联任务</el-button>
            <el-button text @click="update(row, 'IGNORE')">忽略</el-button>
          </template>
          <el-button v-if="row.state === 'LINKED'" link type="primary" @click="choose(row)">更正关联</el-button>
          <el-button v-if="row.state === 'IGNORED' && !manage" link @click="update(row, 'RESTORE')">恢复</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-dialog
      :model-value="!!selected"
      @close="selected = null"
      title="关联工作任务"
      width="min(520px,94vw)"
      append-to-body>
      <template v-if="selected">
        <p>
          {{
            selected.batch ? '将选中的 ' + selected.batch.length + ' 条提交关联到同一任务' : selected.commit?.message
          }}
        </p>
        <p>仅可关联作者有执行权限的未开始或执行中任务。不会自动变更任务阶段。</p>
        <el-select v-model="target" filterable placeholder="搜索任务编号或名称" style="width: 100%">
          <el-option
            v-for="t in data.tasks"
            :key="t.id"
            :value="t.id"
            :disabled="t.id === selected.issue_id"
            :label="codeLabel(t.code) + ' · ' + t.name" />
        </el-select>
        <el-input
          v-if="selected.issue_id"
          v-model="reason"
          maxlength="200"
          placeholder="请填写更正原因，已提测的记录不可覆盖"
          style="margin-top: 14px" />
      </template>
      <template #footer
        ><el-button :disabled="busy" @click="selected = null">取消</el-button>
        <el-button
          type="primary"
          :disabled="!target || (selected?.issue_id && !reason.trim())"
          :loading="busy"
          @click="update(selected, 'LINK')"
          >确认关联</el-button
        >
      </template>
    </el-dialog>
  </section>
</template>
<style scoped>
.claim { display:flex; gap:12px; align-items:center; padding:12px; background:var(--el-color-primary-light-9); margin:8px 0; flex-wrap:wrap }
.claim span:first-child { margin-right:auto }
.claims p { font-size:13px; color:var(--el-text-color-regular); line-height:1.6 }
.delivery-tools {
  justify-content: flex-start;
  margin-bottom: 18px;
}
.project-captures :deep(.el-radio-button__inner) {
  position: relative;
  overflow: visible;
}
.unlinked-count {
  position: absolute;
  z-index: 2;
  top: 0;
  right: 0;
  transform: translate(35%, -50%);
  box-sizing: border-box;
  min-width: 19px;
  padding: 0 5px;
  border: 1px solid var(--el-bg-color);
  border-radius: 12px;
  background: var(--el-color-danger);
  color: #fff;
  font: 600 12px/17px Arial, sans-serif;
  text-align: center;
}
.delivery-tools .el-input {
  flex: 1 1 230px;
}
small {
  color: var(--el-text-color-secondary);
}
a {
  color: var(--el-color-primary);
  text-decoration: none;
  overflow-wrap: anywhere;
}
</style>
