<script setup>
// 成员与小组（第 4 章）：角色多选、组长管辖小组、按角色限制开关、交付提醒设置。
import { ref, reactive, computed, getCurrentInstance } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import DeleteReview from './DeleteReview.vue'
import Page from '@/delivery/Layout.vue'
import { githubAccountError } from './githubAccount'
import { api, useMe, loadMe, loadPeople, useLive, ROLE } from './core'
const route = useRoute()
const p = route.params.projectId
import EnrollMember from './EnrollMember.vue'
const me = useMe()
const bus = getCurrentInstance().proxy.$bus
const data = ref({ actions: {}, teams: [], members: [] })
const identities=ref({}), githubMember=ref(null), githubLogin=ref(''), savingIdentity=ref(false)
const identityError=ref('')
const inputError=computed(()=>githubAccountError(githubLogin.value))
function openIdentity(member) {
  identityError.value=''
  githubMember.value=member
  githubLogin.value=identities.value[member.user_id]?.login || ''
}
async function saveIdentity(remove=false) {
  if(savingIdentity.value || !githubMember.value) return
  if(!remove && inputError.value) {
    identityError.value=inputError.value
    ElMessage.warning(identityError.value)
    return
  }
  const member=githubMember.value
  const current=identities.value[member.user_id]
  const endpoint='/projects/'+p+'/github/identities/'+member.user_id
  savingIdentity.value=true
  try {
    if(remove) await api.del(endpoint,{previousId:current.github_id})
    else await api.put(endpoint,{login:githubLogin.value.trim(),previousId:current?.github_id})
  } catch(error) {
    // HTTP 拦截器已弹出服务端提示。保留对话框和具体原因，方便直接修正。
    identityError.value=error?.data?.message || '无法连接服务，请检查网络后重试'
    return
  } finally { savingIdentity.value=false }
  githubMember.value=null
  ElMessage.success(remove?'已解除 '+member.nickname+' 的 GitHub 绑定':member.nickname+' 的 GitHub 账号已核验并绑定')
  await load()
}
async function load() {
  data.value = await api.get('/projects/' + p + '/teams')
  identities.value=data.value.actions.canConfigure ? Object.fromEntries((await api.get('/projects/'+p+'/github/identities')).map(x=>[x.user_id,x])) : {}
}
load()
useLive(load)
const act = computed(() => data.value.actions || {})
const split = (v) => (v ? String(v).split(',') : [])
const teamName = (id) => data.value.teams.find((t) => String(t.id) === String(id))?.name || ''
const ROLE_TIPS = {
  PM: '创建需求和任务、归档、关闭迭代、管理成员',
  ASSISTANT: '维护会议、签约等事件和节点图文，不负责审批',
  PRODUCT: '创建需求、编写和评审设计、拆解任务',
  LEAD: '查看设计已归档的需求，管理所辖小组的任务',
  DEV: '执行任务：提交进展、确认完成',
  TEST: '执行测试，可被自动分配为测试人',
  GUEST: '只读，不参与流程'
}
async function refreshAll() {
  await Promise.all([load(), loadMe(p, true), loadPeople(p, true)])
}

// ---------- 权限开关与设置 ----------
const switching = ref(false)
async function workflow(feature,enabled) {
  if (switching.value) return
  if (feature === 'testing' && !enabled) {
    const ok = await ElMessageBox.confirm('待测试、测试中和待归档的任务将回到执行中，由负责人确认完成。清除未完成任务的测试人，保留已有用例和历史记录。重新开启后需重新提测。','关闭测试流程',{confirmButtonText:'确认关闭',cancelButtonText:'取消',type:'warning'}).then(()=>true,()=>false)
    if (!ok) return
  }
  switching.value=true
  try {
    await api.put('/projects/' + p + '/workflow/' + feature,{enabled, revision:act.value.revision})
    ElMessage.success('项目设置已更新')
  } finally { switching.value=false; await refreshAll() }
}
async function setDesignReview(enabled) {
  try {
    await api.put('/projects/' + p + '/design-review', { enabled, revision: act.value.revision })
    ElMessage.success(enabled ? '已开启需求设计评审' : '后续设计提交将直接归档')
  } finally {
    await refreshAll()
  }
}
async function toggle(enabled) {
  try {
    await ElMessageBox.confirm(
      enabled
        ? '开启后，各项操作按成员角色限制。'
        : '关闭后，所有正式成员（访客除外）共享日常业务操作权限；成员与角色仍只能由项目经理管理。',
      enabled ? '开启按角色限制权限' : '关闭按角色限制权限'
    )
  } catch {
    return
  }
  await api.put('/projects/' + p + '/role-restriction', { enabled, revision: act.value.revision })
  ElMessage.success('权限模式已更新')
  refreshAll()
}
const settings = reactive({ dueSoonDays: 2, staleDays: 3 })
const settingsOpen = ref(false)
function openSettings() {
  Object.assign(settings, { dueSoonDays: me.value.settings?.due_soon_days ?? 2, staleDays: me.value.settings?.stale_days ?? 3 })
  settingsOpen.value = true
}
async function saveSettings() {
  try {
    await api.put('/projects/' + p + '/delivery-settings', { ...settings, revision: act.value.revision })
    settingsOpen.value = false
    ElMessage.success('提醒设置已保存')
    refreshAll()
  } catch {
    /* 已提示 */
  }
}

// ---------- 小组 ----------
async function editTeam(t) {
  let value
  try {
    ;({ value } = await ElMessageBox.prompt('小组名称，例如：后端组、移动端组', t ? '重命名小组' : '添加小组', {
      inputValue: t?.name || '',
      inputPattern: /\S+/,
      inputErrorMessage: '名称不能为空',
      inputPlaceholder: '小组名称'
    }))
  } catch {
    return
  }
  if (t) await api.put('/projects/' + p + '/teams/' + t.id, { name: value })
  else await api.post('/projects/' + p + '/teams', { name: value })
  refreshAll()
}
const deleteReview=ref(null)

// ---------- 成员设置 ----------
const cur = ref(null)
const form = reactive({ roles: [], leadTeams: [], teams: [], main: '' })
function edit(m) {
  cur.value = m
  const teams = split(m.teams)
  Object.assign(form, { roles: split(m.roles), leadTeams: split(m.scopes), teams, main: teams[0] || '' })
}
function onRoles(v) {
  if (v.includes('GUEST') && v.length > 1) form.roles = v[v.length - 1] === 'GUEST' ? ['GUEST'] : v.filter((r) => r !== 'GUEST')
  if (v.includes('ASSISTANT') && !v.includes('GUEST')) {
    form.roles = ['PM','PRODUCT','LEAD'].includes(v.at(-1)) ? v.filter(r => r !== 'ASSISTANT') : v.filter(r => !['PM','PRODUCT','LEAD'].includes(r))
  }
  if (!form.roles.includes('LEAD')) form.leadTeams = []
}
const saving = ref(false)
async function save() {
  const m = cur.value
  saving.value = true
  try {
    if (act.value.canConfigure && (form.roles.join() !== split(m.roles).join() || form.leadTeams.join() !== split(m.scopes).join()))
      await api.put('/projects/' + p + '/members/' + m.id + '/roles', { roles: form.roles, teamIds: form.leadTeams, revision: act.value.revision })
    if (act.value.canEditTeams) {
      for (const id of split(m.teams)) if (!form.teams.includes(id)) await api.del('/teams/' + id + '/members/' + m.user_id)
      const primary = form.teams.includes(form.main) ? form.main : form.teams[0]
      for (const id of form.teams) await api.post('/teams/' + id + '/members', { userId: m.user_id, main: id === primary })
    }
    cur.value = null
    ElMessage.success('成员设置已更新')
  } catch {
    /* 已提示 */
  } finally {
    saving.value = false
    refreshAll()
  }
}
function visibleRoles(input) {
  const roles = split(input).filter(r => act.value.testing || r!=='TEST')
  return roles.length ? roles : ['MEMBER']
}
const allowedRoles = computed(()=>Object.fromEntries(Object.entries(ROLE).filter(([k])=>act.value.testing || k!=='TEST')))
const ROLE_TAG = { PM: 'danger', ASSISTANT: 'success', PRODUCT: 'warning', LEAD: 'success', DEV: 'primary', TEST: '', GUEST: 'info' }
</script>
<template>
  <Page title="成员与小组" :caption="data.members.length + ' 位项目成员。角色决定能做什么，小组用于看板分组和组长管辖范围。'">
    <template #actions>
      <EnrollMember v-if="act.canConfigure" @added="refreshAll" />
      <el-button icon="User" @click="bus.$emit('openInvitationDialog')">{{ act.canConfigure ? '邀请或移除成员' : '成员信息与退出' }}</el-button>
      <el-button v-if="act.canEditTeams" type="primary" icon="Plus" @click="editTeam()">添加小组</el-button>
    </template>

    <div class="delivery-card mode">
      <div>
        <b>按角色限制权限</b>
        <el-switch :model-value="act.tiered" :disabled="!act.canConfigure" style="margin-left: 10px" @change="toggle" />
        <p class="delivery-muted">
          {{ act.tiered ? '已开启：各项操作按角色限制。' : '已关闭：所有正式成员（访客除外）共享日常业务操作权限。成员与角色仍只能由项目经理管理。' }}
        </p>
      </div>
      <div v-if="me.can?.manageSettings" class="mode-right">
        <span class="delivery-muted">即将到期提前 {{ me.settings?.due_soon_days }} 天提醒，{{ me.settings?.stale_days }} 个工作日无进展视为停滞</span>
        <el-button link type="primary" @click="openSettings">修改提醒设置</el-button>
      </div>
    </div>

    <div class="delivery-card mode" v-if="me.can?.manageSettings">
      <div>
        <b>需求设计评审</b>
        <el-switch :model-value="act.designReview" aria-label="需求设计评审" style="margin-left: 10px" @change="setDesignReview" />
        <p class="delivery-muted">
          {{ act.designReview ? '提交设计后由评审人确认。已有需求如缺评审人或设计截止日期，请先编辑补齐。' : '提交设计即归档，可直接拆解任务。无需填写评审人和截止日期，已送审的设计仍按原流程处理。' }}
        </p>
      </div>
    </div>

    <div v-if="act.canConfigure" class="delivery-card mode">
      <div><b>测试流程</b>
        <el-switch :model-value="act.testing" aria-label="测试流程" :disabled="switching" style="margin-left:10px" @change="v=>workflow('testing',v)" />
        <p class="delivery-muted">{{ act.testing ? '开发任务提测后由测试人执行用例，测试通过后归档。' : '负责人自行核验成果后直接完成任务。开启后恢复用例和历史记录。' }}</p>
      </div>
    </div>
    <div v-if="act.canConfigure" class="delivery-card mode">
      <div><b>向正式成员开放开发者接口</b>
        <el-switch :model-value="act.memberApi" aria-label="向正式成员开放开发者接口" :disabled="switching" style="margin-left:10px" @change="v=>workflow('member-api',v)" />
        <p class="delivery-muted">{{ act.memberApi ? '成员可按项目职责生成令牌、查看接口提示词并自动录入。关闭后原令牌立即失去本项目访问权。' : '仅管理员和项目经理可用。其他成员在网页上手动更新，仍可使用本地启动和上线提示词。' }}</p>
      </div>
    </div>
    <div class="groups">
      <div v-for="t in data.teams" :key="t.id" class="delivery-card team">
        <b>{{ t.name }}</b>
        <p class="delivery-muted">
          {{ data.members.filter((m) => split(m.teams).includes(String(t.id))).length }} 人 · 组长：{{ data.members.filter((m) => split(m.scopes).includes(String(t.id))).map((m) => m.nickname).join('、') || '未设置' }}
        </p>
        <template v-if="act.canEditTeams">
          <el-button link type="primary" @click="editTeam(t)">重命名</el-button>
          <el-button link @click="deleteReview.open(t)">删除</el-button>
        </template>
      </div>
      <div v-if="!data.teams.length" class="delivery-muted">还没有小组。小组不是必需的，人数较多时可按方向分组。</div>
    </div>

    <el-dialog :model-value="!!githubMember" :close-on-click-modal="!savingIdentity" :close-on-press-escape="!savingIdentity" :show-close="!savingIdentity" @close="githubMember=null" title="绑定 GitHub 账号" width="min(470px,94vw)" append-to-body>
      <template v-if="githubMember">
        <p>请确认账号属于 {{githubMember.nickname}}。绑定后，按 GitHub 作者 ID 识别此成员的提交，不授予私库访问权。</p>
        <el-input v-model="githubLogin" :disabled="savingIdentity" clearable placeholder="用户名或 https://github.com/用户名" @input="identityError=''" @keyup.enter="saveIdentity()"/>
        <el-alert v-if="identityError || (githubLogin && inputError)" type="error" :closable="false" show-icon
          :title="identityError || inputError" style="margin-top:10px"/>
        <p v-else class="delivery-muted">支持用户名、@用户名或 GitHub 个人主页。保存时会核验账号是否存在。</p>
        <p v-if="identities[githubMember.user_id]">当前账号 @{{identities[githubMember.user_id].login}} · ID {{identities[githubMember.user_id].github_id}}</p>
      </template>
      <template #footer>
        <el-popconfirm v-if="githubMember && identities[githubMember.user_id]" title="确认解绑？已登记的成果归属不变。" @confirm="saveIdentity(true)">
          <template #reference><el-button type="danger" text :disabled="savingIdentity">解除绑定</el-button></template>
        </el-popconfirm>
        <el-button :disabled="savingIdentity" @click="githubMember=null">取消</el-button>
        <el-button type="primary" :loading="savingIdentity" :disabled="!githubLogin.trim()" @click="saveIdentity()">确认归属并绑定</el-button>
      </template>
    </el-dialog>
    <el-table :data="data.members">
      <el-table-column label="成员" min-width="150">
        <template #default="{ row }">
          {{ row.nickname }}<el-tag v-if="row.role === 'OWNER'" size="small" effect="plain" style="margin-left: 6px">项目所有者</el-tag>
          <div class="delivery-muted">{{ row.username }}{{ row.enabled ? '' : ' · 已停用' }}</div>
        </template>
      </el-table-column>
      <el-table-column v-if="act.canConfigure" label="GitHub 账号" min-width="160">
        <template #default="{ row }">
          <el-link v-if="identities[row.user_id] || (row.enabled && !split(row.roles).includes('GUEST'))" type="primary" @click="openIdentity(row)">
            {{identities[row.user_id]?'@'+identities[row.user_id].login:'绑定 GitHub'}}
          </el-link><span v-else>—</span>
        </template>
      </el-table-column>
      <el-table-column label="角色" min-width="200">
        <template #default="{ row }">
          <el-tag v-for="r in visibleRoles(row.roles)" :key="r" size="small" :type="ROLE_TAG[r]" style="margin: 2px 4px 2px 0">{{ ROLE[r] || '成员' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="管辖小组" min-width="120">
        <template #default="{ row }">{{ split(row.scopes).map(teamName).join('、') || '—' }}</template>
      </el-table-column>
      <el-table-column label="所属小组" min-width="140">
        <template #default="{ row }">
          <template v-for="(id, i) in split(row.teams)" :key="id">{{ i ? '、' : '' }}{{ teamName(id) }}<small v-if="i === 0 && split(row.teams).length > 1" class="delivery-muted">（主）</small></template>
          <span v-if="!row.teams">—</span>
        </template>
      </el-table-column>
      <el-table-column v-if="act.canConfigure || act.canEditTeams" width="80">
        <template #default="{ row }"><el-button link type="primary" @click="edit(row)">设置</el-button></template>
      </el-table-column>
    </el-table>

    <el-dialog v-if="cur" :model-value="true" :title="cur.nickname + ' · 成员设置'" width="min(560px, 94vw)" append-to-body @close="cur = null">
      <el-form label-position="top" @submit.prevent>
        <el-form-item v-if="act.canConfigure" label="角色（可多选）" required>
          <el-checkbox-group v-model="form.roles" class="roles" @change="onRoles">
            <el-checkbox v-for="(n, k) in allowedRoles" :key="k" :value="k" :disabled="cur.role === 'OWNER' && ['PM','ASSISTANT'].includes(k)">
              <b>{{ n }}</b><span class="delivery-muted"> {{ ROLE_TIPS[k] }}</span>
            </el-checkbox>
          </el-checkbox-group>
          <div v-if="cur.role === 'OWNER'" class="delivery-muted">项目所有者必须保留项目经理角色，如需调整请先移交项目。</div>
        </el-form-item>
        <el-form-item v-if="act.canConfigure && form.roles.includes('LEAD')" label="管辖小组" required>
          <el-select v-model="form.leadTeams" multiple placeholder="选择该组长负责的小组" style="width: 100%">
            <el-option v-for="t in data.teams" :key="t.id" :label="t.name" :value="String(t.id)" />
          </el-select>
          <div class="delivery-muted">{{ data.teams.length ? '组长可以为管辖小组的成员创建和安排任务' : '请先添加小组' }}</div>
        </el-form-item>
        <template v-if="act.canEditTeams">
          <el-form-item label="所属小组">
            <el-select v-model="form.teams" multiple placeholder="可不加入小组" style="width: 100%">
              <el-option v-for="t in data.teams" :key="t.id" :label="t.name" :value="String(t.id)" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="form.teams.length > 1" label="主小组">
            <el-select v-model="form.main" style="width: 100%">
              <el-option v-for="id in form.teams" :key="id" :label="teamName(id)" :value="id" />
            </el-select>
            <div class="delivery-muted">新建任务时默认归入负责人的主小组</div>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="cur = null">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="settingsOpen" title="提醒设置" width="440px" append-to-body>
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="即将到期提前天数">
          <el-input-number v-model="settings.dueSoonDays" :min="0" :max="30" />
          <div class="delivery-muted">截止前多少天开始标记「即将到期」并提醒负责人（0 表示只在当天）</div>
        </el-form-item>
        <el-form-item label="停滞天数（工作日）">
          <el-input-number v-model="settings.staleDays" :min="1" :max="30" />
          <div class="delivery-muted">执行中的任务连续多少个工作日没有进展视为停滞</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="settingsOpen = false">取消</el-button>
        <el-button type="primary" @click="saveSettings">保存</el-button>
      </template>
    </el-dialog>
    <DeleteReview ref="deleteReview" :project-id="p" team @deleted="refreshAll"/>
  </Page>
</template>
<style scoped>
.mode { display: flex; justify-content: space-between; gap: 16px; flex-wrap: wrap; align-items: center; }
.mode-right { display: flex; flex-direction: column; align-items: flex-end; gap: 4px; }
.groups { display: grid; grid-template-columns: repeat(auto-fill, minmax(200px, 1fr)); gap: 12px; margin-bottom: 16px; }
.team p { margin: 6px 0; }
.roles { display: flex; flex-direction: column; align-items: flex-start; }
.roles .el-checkbox { height: auto; margin: 3px 0; }
</style>
