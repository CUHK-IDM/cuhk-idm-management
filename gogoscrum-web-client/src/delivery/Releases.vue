<script setup>
import { computed, ref, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import Layout from './Layout.vue'
import { get, post, put, can, projectPath, useTeam, states, fmt, names, user } from './shared'
const { p, me, members, member } = useTeam()
const route = useRoute()
const router = useRouter()
const tab = ref('basic'),
  showAll = ref(false)
const roots = computed(() => saved.value?.issues?.filter((i) => !i.requirement_id) || [])
const checks = computed(() => Object.entries(saved.value?.checks || {}))
const remaining = computed(() => checks.value.filter(([, v]) => !v))
const displayChecks = computed(() => (showAll.value || frozen.value ? checks.value : remaining.value))
function reportSummary(report) {
  let stats = report.case_summary
  if (typeof stats === 'string') {
    try {
      stats = JSON.parse(stats)
    } catch {
      stats = null
    }
  }
  if (stats?.caseCount == null) return '已归档'
  const counts = Object.fromEntries((stats.caseByStatusSummary || []).map((x) => [x.key, Number(x.value)]))
  const totals = '共 ' + stats.caseCount + ' 项 · 已执行 ' + (stats.executedCaseCount || 0) + ' 项'
  return stats.caseByStatusSummary?.length
    ? totals + ' · 通过 ' + (counts.SUCCESS || 0) + ' 项 · 失败 ' + (counts.FAILED || 0) + ' 项'
    : totals
}
const remedies = {
  实际交付工作项全部完成: ['选择交付内容', 'scope'],
  核心用例在最近一轮测试中全部通过: ['查看用例结果', 'tasks?view=cases'],
  项目无未关闭阻断缺陷: ['查看任务', 'tasks'],
  本次重要缺陷完成复测: ['查看任务', 'tasks'],
  已确认本次发布范围: ['确认发布范围', 'approve'],
  已填写构建编号: ['填写构建编号', 'prepare'],
  已填写回退方案: ['补充回退方案', 'prepare']
}
function resolveCheck(key) {
  const dest = remedies[key]?.[1]
  if (dest === 'approve') return act('approve')
  if (dest === 'scope' || dest === 'prepare') return edit(detail.value, dest)
  if (dest) router.push('/projects/' + p + '/' + dest)
}
const versions = ref([]),
  catalog = ref({ items: [], reports: [] }),
  detail = ref(),
  form = ref(),
  saving = ref(false),
  stale = ref(false)
const root = projectPath(p),
  endpoint = '/api/releases/'
const stateFilter = ref(route.query.state || '')
const rows = computed(() => versions.value.filter((v) => !stateFilter.value || v.state === stateFilter.value))
const frozen = computed(() => !!detail.value?.published_at)
const saved = computed(() => {
  const s = detail.value?.snapshot
  return s ? (typeof s === 'string' ? JSON.parse(s) : s) : detail.value
})
const writable = computed(() => can(me.value))
const ok = computed(() => Object.values(detail.value?.checks || {}).every(Boolean))
const labels = {
  approve: '确认发布范围',
  ready: '标记可发布',
  publish: '登记上线',
  verify: '上线验证',
  rollback: '登记回退',
  plan: '撤回计划',
  EDIT: '编辑版本'
}
const badge = { PLANNED: 'warning', READY: 'primary', PUBLISHED: 'success', ROLLED_BACK: 'danger' }
async function load() {
  versions.value = (await get(root + '/releases')).data
}
async function view(id) {
  showAll.value = false
  detail.value = (await get(endpoint + id)).data
  stale.value = false
}
async function edit(v, section = 'basic') {
  tab.value = section
  if (v) catalog.value = (await get(root + '/catalog')).data
  form.value = v
    ? {
        id: v.id,
        revision: v.revision,
        versionNo: v.version_no,
        name: v.name,
        ownerId: v.owner_id,
        buildNo: v.build_no,
        plannedAt: v.planned_at ? new Date(v.planned_at) : null,
        notes: v.notes,
        risks: v.risks,
        rollbackPlan: v.rollback_plan,
        issues: v.issues.filter((i) => !i.requirement_id).map((i) => i.id),
        reports: v.reports.map((i) => i.id)
      }
    : { ownerId: user(), issues: [], reports: [] }
}
function eligible(i) {
  return !i.requirement_id && i.completed_time && (i.type !== 'REQUIREMENT' || i.requirement_status === 'DONE')
}
function notes() {
  form.value.notes = catalog.value.items
    .filter((i) => form.value.issues.includes(i.id))
    .map((i) => '• ' + names[i.type] + ' ' + i.code + ' ' + i.name)
    .join('\n')
}
async function save() {
  if (!form.value.name?.trim() || !form.value.versionNo?.trim() || !form.value.ownerId) {
    tab.value = 'basic'
    return ElMessage.warning('请填写版本号、名称和负责人')
  }
  saving.value = true
  try {
    let v = { ...form.value }
    if (v.plannedAt instanceof Date) {
      const t = v.plannedAt
      v.plannedAt = new Date(t.getTime() - t.getTimezoneOffset() * 60000).toISOString().slice(0, 19)
    }
    let { data } = await (v.id ? put(endpoint + v.id, v) : post(root + '/releases', v))
    form.value = null
    detail.value = data
    await load()
    ElMessage.success(data.approved_by ? '已保存，交付范围未变' : v.id ? '已保存' : '版本已创建，请选择交付内容')
  } finally {
    saving.value = false
  }
}
async function act(a) {
  const v = detail.value
  const { value } = await ElMessageBox.prompt(
    a === 'publish'
      ? '请确认实际部署已完成，并填写环境及结果。此操作只登记实际发布。'
      : '请填写操作说明、验证结果或回退依据',
    labels[a],
    { confirmButtonText: labels[a], inputType: 'textarea', inputPattern: /\S+/, inputErrorMessage: '请填写操作说明' }
  )
  detail.value = (await post(endpoint + v.id + '/' + a, { note: value, revision: v.revision })).data
  await load()
  ElMessage.success('操作已记录')
}
let timer
onMounted(() => {
  load().then(() => {
    if (route.query.id && versions.value.some((v) => v.id === route.query.id)) view(route.query.id)
  })
  timer = setInterval(async () => {
    if (!document.hidden) {
      await load()
      if (detail.value && versions.value.find((v) => v.id === detail.value.id)?.revision !== detail.value.revision) {
        if (form.value) stale.value = true
        else await view(detail.value.id)
      }
    }
  }, 5000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>
<template>
  <Layout title="版本发布" caption="核对交付范围、测试证据和实际部署结果">
    <template #actions
      ><el-button icon="Refresh" @click="load">刷新</el-button
      ><el-button v-if="writable" type="primary" icon="Plus" @click="edit()">新建版本</el-button></template
    >
    <div class="delivery-tools">
      <el-select clearable v-model="stateFilter" placeholder="全部状态"
        ><el-option v-for="(v, k) in states" :key="k" :value="k" :label="v"
      /></el-select>
    </div>
    <el-table :data="rows" empty-text="暂无版本记录" @row-click="(v) => view(v.id)" style="cursor: pointer">
      <el-table-column label="版本" min-width="144"
        ><template #default="{ row }"
          ><el-link type="primary">{{ row.version_no }}</el-link></template
        ></el-table-column
      >
      <el-table-column label="发布内容" prop="name" min-width="200" />
      <el-table-column label="工作项" prop="item_count" width="84" />
      <el-table-column label="负责人" prop="owner_name" width="105" />
      <el-table-column label="计划发布时间" min-width="170"
        ><template #default="{ row }">{{ fmt(row.planned_at) }}</template></el-table-column
      >
      <el-table-column label="状态" width="108"
        ><template #default="{ row }"
          ><el-tag :type="badge[row.state]">{{ states[row.state] }}</el-tag>
          <div class="delivery-muted" v-if="row.state === 'PUBLISHED' && !row.verified">待上线验证</div></template
        ></el-table-column
      >
    </el-table>
    <el-drawer
      v-if="detail"
      :model-value="true"
      class="delivery-drawer"
      size="min(740px,95vw)"
      append-to-body
      @close="detail = null"
      :title="detail.version_no + ' · ' + detail.name">
      <div class="delivery-tools">
        <el-tag :type="badge[detail.state]">{{ states[detail.state] }}</el-tag
        ><span>{{ member(detail.owner_id) }} · {{ detail.build_no || '未设置构建号' }}</span>
        <el-button v-if="!frozen && writable" link type="primary" @click="edit(detail)">编辑版本</el-button>
        <el-button link icon="Refresh" @click="view(detail.id)">重新检查</el-button>
      </div>
      <div class="delivery-card">
        <h3>
          {{ frozen ? '上线时的交付快照' : '本次交付' }} ·
          {{ roots.filter((i) => i.type === 'REQUIREMENT').length }} 条需求 ·
          {{ roots.filter((i) => i.type !== 'REQUIREMENT').length }} 项独立工作
        </h3>
        <el-button v-if="!frozen && writable" type="primary" plain @click="edit(detail, 'scope')">{{
          roots.length ? '调整交付范围' : '选择交付内容'
        }}</el-button>
        <el-button v-if="!frozen && writable" @click="edit(detail, 'prepare')">上线准备</el-button>
        <p>计划 {{ fmt(detail.planned_at) }}　实际 {{ fmt(detail.published_at) }}</p>
        <p style="white-space: pre-wrap">{{ saved.notes || '暂无发布说明' }}</p>
        <div v-for="i in roots" :key="i.id" style="margin: 9px 0">
          <el-tag size="small" :type="i.completed_time ? 'success' : 'warning'">{{
            i.completed_time ? '已完成' : '待完成'
          }}</el-tag
          >　{{ names[i.type] }} #{{ i.code }}　{{ i.name }}
          <details
            v-if="i.type === 'REQUIREMENT' && saved.issues.some((x) => x.requirement_id === i.id)"
            style="margin: 8px 0 8px 18px">
            <summary class="fold-label">归属任务和缺陷</summary>
            <p v-for="x in saved.issues.filter((x) => x.requirement_id === i.id)" :key="x.id">
              {{ names[x.type] }} · {{ x.name }}
            </p>
          </details>
        </div>
        <div>
          测试报告　<router-link v-for="r in saved.reports" :key="r.id" :to="'/projects/' + p + '/test/reports/' + r.id"
            >{{ r.name }}　</router-link
          >
        </div>
        <el-alert
          v-if="!frozen && saved.reruns?.length"
          type="warning"
          :closable="false"
          title="报告生成后有用例重新执行，请生成新报告并更新引用。">
          <p v-for="r in saved.reruns" :key="r.report_id + '-' + r.code">
            <router-link :to="'/projects/' + p + '/test/plans/' + r.test_plan_id">{{ r.report_name }}</router-link>
            · TC-{{ r.code }} {{ r.name }} · {{ fmt(r.updated_time) }}
          </p>
        </el-alert>
        <details v-if="frozen">
          <summary>查看上线时的测试摘要</summary>
          <p v-for="r in saved.reports" :key="r.id">
            {{ r.name }} · {{ reportSummary(r) }} · {{ r.created_time ? '报告生成' : '上线' }}
            {{ fmt(r.created_time || detail.published_at) }}
          </p>
        </details>
      </div>
      <div class="delivery-card">
        <h3>{{ frozen ? '上线时的发布检查' : '发布检查' }}</h3>
        <p v-if="frozen && saved.checks?.['产品负责人已验收'] !== undefined" class="delivery-muted">
          旧版发布记录保留当时的检查名称和结果。
        </p>
        <div v-if="!frozen" class="delivery-tools">
          <span>{{ checks.length - remaining.length }} / {{ checks.length }} 已通过</span>
          <el-button link type="primary" @click="showAll = !showAll">{{
            showAll ? '只看待处理' : '查看全部检查'
          }}</el-button>
        </div>
        <div v-for="[key, pass] in displayChecks" :key="key" style="line-height: 32px">
          <el-button
            v-if="
              !pass &&
              !frozen &&
              writable &&
              remedies[key] &&
              !(remedies[key][1] === 'approve' && !saved.checks['实际交付工作项全部完成'])
            "
            link
            type="primary"
            style="float: right"
            @click="resolveCheck(key)"
            >{{ remedies[key][0] }}</el-button
          >
          <span :style="{ color: pass ? 'var(--el-color-success)' : 'var(--el-color-warning)' }">{{
            pass ? '✓ 通过' : '○ 待处理'
          }}</span
          >　{{ key }}
        </div>
      </div>
      <div class="delivery-card">
        <h3>测试证据</h3>
        <p class="delivery-muted">
          交付范围内每项任务的测试记录即本版本的测试证据：核心用例需在任务最近一轮测试中全部通过。可在「任务 → 全部用例」查看每条用例的最近结果。
        </p>
        <p v-for="plan in detail.regressionTests" :key="plan.id" class="delivery-muted">
          旧版回归计划：{{ plan.name }} · {{ plan.case_count }} 个用例 · 通过 {{ plan.success_count }}
        </p>
      </div>
      <div class="delivery-card">
        <h3>已知风险与回退方案</h3>
        <p>{{ saved.risks || '暂无风险说明' }}</p>
        <p style="white-space: pre-wrap">{{ saved.rollback_plan || '尚未填写回退方案' }}</p>
      </div>
      <h3>操作记录</h3>
      <el-timeline
        ><el-timeline-item v-for="e in detail.events" :timestamp="fmt(e.created_at)" :key="e.id"
          >{{ e.nickname }} · {{ labels[e.action.toLowerCase()] || labels[e.action] }} · {{ e.note }}</el-timeline-item
        ></el-timeline
      >
      <template #footer>
        <template v-if="writable">
          <el-button
            v-if="detail.state === 'PLANNED' && detail.approved_by"
            type="primary"
            :disabled="!ok"
            @click="act('ready')"
            >标记可发布</el-button
          >
          <template v-if="detail.state === 'READY'"
            ><el-button @click="act('plan')">撤回计划</el-button
            ><el-button type="primary" :disabled="!ok" @click="act('publish')">登记上线</el-button></template
          >
          <template v-if="detail.state === 'PUBLISHED'"
            ><el-button type="danger" plain @click="act('rollback')">登记回退</el-button
            ><el-button type="primary" @click="act('verify')">上线验证</el-button></template
          >
        </template></template
      ></el-drawer
    >
    <el-dialog
      v-if="form"
      :model-value="true"
      append-to-body
      @close="form = null"
      :title="form.id ? '编辑版本' : '创建发布计划'"
      width="min(700px,94vw)">
      <el-alert v-if="stale" title="版本已被其他人修改，请先保留草稿并刷新" type="warning" />
      <el-tabs v-if="form.id" v-model="tab">
        <el-tab-pane label="基本信息" name="basic" /><el-tab-pane label="交付范围" name="scope" /><el-tab-pane
          label="上线准备"
          name="prepare" />
      </el-tabs>
      <div v-if="tab === 'basic'" class="delivery-grid">
        <div><label>版本号</label><el-input v-model="form.versionNo" placeholder="V1.0.0" /></div>
        <div><label>发布名称</label><el-input v-model="form.name" maxlength="200" placeholder="例如：五月订单功能版本" /></div>
        <div>
          <label>发布负责人</label
          ><el-select v-model="form.ownerId" placeholder="负责上线和回退决策的人"
            ><el-option v-for="m in members.filter(can)" :key="m.id" :value="m.user_id" :label="m.nickname"
          /></el-select>
        </div>
        <div>
          <label>计划时间</label
          ><el-date-picker
            type="datetime"
            v-model="form.plannedAt"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="计划上线时间"
            style="width: 100%" />
        </div>
      </div>
      <div v-if="form.id && tab === 'scope'" class="delivery-grid">
        <div class="delivery-wide">
          <label>交付范围（选择需求将包含其全部已归档任务）</label
          ><el-select multiple filterable v-model="form.issues" placeholder="选择已完成的需求，或已归档的内部安排任务"
            ><el-option
              v-for="i in catalog.items.filter((i) => eligible(i) || form.issues.includes(i.id))"
              :key="i.id"
              :value="i.id"
              :label="
                i.code + ' · ' + i.name + ' · ' + (eligible(i) ? names[i.type] : '未满足条件，请移除或完成后再保存')
              "
          /></el-select>
        </div>
        <div class="delivery-wide">
          <label>发布说明　<el-button type="primary" link @click="notes">从工作项生成草稿</el-button></label
          ><el-input type="textarea" :rows="3" v-model="form.notes" placeholder="面向使用者说明本次新增和修改的内容" />
        </div>
      </div>
      <div v-if="form.id && tab === 'prepare'" class="delivery-grid">
        <div>
          <label>测试报告（选填，旧版测试计划生成）</label
          ><el-select multiple filterable v-model="form.reports" placeholder="选填，关联测试报告"
            ><el-option v-for="r in catalog.reports" :key="r.id" :value="r.id" :label="r.name"
          /></el-select>
        </div>
        <div><label>构建编号</label><el-input v-model="form.buildNo" maxlength="100" placeholder="例如：CI 流水线编号或镜像标签" /></div>
        <div><label>已知风险</label><el-input type="textarea" :rows="3" v-model="form.risks" placeholder="上线可能影响的功能、数据或用户" /></div>
        <div><label>回退条件、步骤与验证</label><el-input type="textarea" :rows="3" v-model="form.rollbackPlan" placeholder="出现什么情况时回退、如何回退、回退后如何确认" /></div>
      </div>
      <template #footer
        ><el-button @click="form = null">取消</el-button
        ><el-button type="primary" :loading="saving" @click="save">{{
          form.id ? '保存修改' : '保存计划'
        }}</el-button></template
      >
    </el-dialog>
  </Layout>
</template>
