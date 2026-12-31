<script setup>
import { computed, ref, watch, onBeforeUnmount, onMounted } from 'vue'
import { useRoute, useRouter, onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import Page from '@/delivery/Layout.vue'
import { api, useMe, useLive, changed, loadMe } from './core'
import { empty, normalizeResource, procurement, downloadCsv } from './resources'
import ResourcePlanner from './ResourcePlanner.vue'
import ResourceEditor from './ResourceEditor.vue'
import ResourceArchitecture from './ResourceArchitecture.vue'
import DeliveryFlow from './DeliveryFlow.vue'
import Choice from './ResourceChoice.vue'
import { installOptions } from './resourceOptions'
import ResourceServices from './ResourceServices.vue'
import TechnologyTable from './TechnologyTable.vue'
import { technologyKey, mergeTechnologies } from './resources'

const router = useRouter()
const me = useMe(),
  route = useRoute(),
  project = computed(() => '/projects/' + route.params.projectId)
const env = ref(['test', 'dev'].includes(route.query.env) ? route.query.env : 'prod'),
  url = computed(() => project.value + '/resources/' + env.value)
const tabs = ['资源与技术', '运维架构', '提交与部署']
const tab = ref(tabs[0]),
  plan = '选型助手'
const draft = ref(empty()),
  member = ref(null),
  snap = ref(null),
  baseline = ref(''),
  editor = ref(false),
  initialType = ref(),
  item = ref(null)
const edit = computed(() => !!snap.value?.editable && !!me.value.can.manageSettings && !member.value)
const view = computed(() => member.value || draft.value)
const dirty = computed(() => !!baseline.value && JSON.stringify(draft.value) !== baseline.value)
const history = ref(false),
  busy = ref(false),
  loading = ref(false),
  repos = ref([]),
  tech = ref(null)
const cards = computed(() => view.value.cards.filter((c) => c.need !== '不需要'))
const host = computed(() => cards.value.find((c) => c.planKey === '主机') || cards.value.find((c) => c.type === '主机'))
const checklist = computed(() => procurement(cards.value))
const info = (c) =>
  c.fields.filter((f) => (f.actual || f.goal) && !['可用 GiB', '使用率 %', '健康检查'].includes(f.label))
function link(c, f) {
  if (c.state === '已到位' && ['项目访问地址','管理后台地址'].includes(f.label)) {
    try {
      const url = new URL(f.actual)
      if (/^https?:$/.test(url.protocol) && !url.username && !url.password && !url.search && !url.hash) return url.href
    } catch { return }
  }
  if (c.type !== '域名' || c.state !== '已到位' || !['域名', '成员端', '管理端'].includes(f.label)) return
  const domain = c.fields.find((x) => x.label === '域名')?.actual
  const path = f.label === '域名' ? '/' : f.actual
  if (/^([a-z0-9][a-z0-9-]*\.)+[a-z]{2,63}$/i.test(domain || '') && /^\/[\w./-]*$/.test(path || ''))
    return 'https://' + domain + path
}
const keyTitle = (f) => f.label.replace(/ (GiB|Mbps|%)$/, '')
const value = (f) => [f.actual || f.goal, f.unit || f.label.match(/ (GiB|Mbps|%)$/)?.[1]].filter(Boolean).join(' ')
const trial = ref(null)
watch(tab, value => {
  trial.value = value === plan ? JSON.parse(JSON.stringify(draft.value)) : null
}, { flush:'sync' })
const excel = ref(), incoming = ref(null), importing = ref(false)
const existing = computed(() => new Set(draft.value.technologies.map(technologyKey)))
const matches = computed(() => incoming.value?.filter(x => existing.value.has(technologyKey(x))).length || 0)
async function importExcel(event) {
  const file=event.target.files?.[0]
  event.target.value=''
  if(!file || !edit.value) return
  if(!/\.xlsx$/i.test(file.name) || file.size>5*1024*1024) return ElMessage.warning('请选择 5 MiB 以内的 .xlsx 文件')
  const body=new FormData(), source=url.value, snapshot=snap.value
  body.append('file',file)
  importing.value=true
  try {
    const rows=await api.post(source+'/technologies/preview',body)
    if(source===url.value && snapshot===snap.value && edit.value) incoming.value=rows
  } finally { importing.value=false }
}
async function applyExcel() {
  const rows=mergeTechnologies(draft.value.technologies,incoming.value)
  if(rows.length>500) return ElMessage.warning('合并后超过 500 项，请精简后重试')
  if(await save({...draft.value,technologies:rows})) incoming.value=null
}
function editTech() {
  const { services, technologies, setup, verify, guide } = draft.value
  tech.value = JSON.parse(JSON.stringify({ services, technologies, setup, verify, guide }))
}
async function updateTech() {
  if (await save({...draft.value, ...tech.value})) tech.value=null
}
const ask = async (text) =>
  ElMessageBox.confirm(text, '项目资源', { type: 'warning', confirmButtonText: '继续', cancelButtonText: '取消' }).then(
    () => true,
    () => false
  )
const leave = () => !busy.value && (!dirty.value || ask('当前编辑区尚未保存，继续将丢失本次改动。'))
onBeforeRouteLeave(leave)
onBeforeRouteUpdate((to, from) => to.params.projectId === from.params.projectId || leave())
function unload(e) {
  if (dirty.value) {
    e.preventDefault()
    e.returnValue = ''
  }
}
onMounted(() => window.addEventListener('beforeunload', unload))
onBeforeUnmount(() => window.removeEventListener('beforeunload', unload))
function hydrate(res) {
  incoming.value=null
  snap.value = res
  draft.value = normalizeResource(res.data)
  baseline.value = JSON.stringify(draft.value)
}
let seq = 0
async function load() {
  const token = ++seq
  loading.value = true
  snap.value = null
  baseline.value = ''
  draft.value = empty()
  member.value = null
  editor.value = history.value = false
  repos.value = []
  tech.value = null
  try {
    const who = await loadMe(route.params.projectId, true)
    if (token !== seq || !who?.menus.includes('resources')) return
    const result = await api.get(url.value, { draft: !!who.can.manageSettings })
    if (token !== seq) return
    hydrate(result)
    if (!edit.value && tab.value === plan) tab.value = tabs[0]
    if (who.can.manageMembers) {
      const rows = await api.get(project.value + '/github/repositories')
      if (token === seq) repos.value = rows
    }
  } finally {
    if (token === seq) loading.value = false
  }
}
watch(url, load, { immediate: true })
watch(
  () => me.value.can.manageSettings,
  (v, old) => {
    if (old && !v && !loading.value) load()
  }
)
useLive(async () => {
  if (!snap.value || busy.value || loading.value) return
  const who = await loadMe(route.params.projectId, true)
  if (!who?.menus.includes('resources')) return load()
  if (!who.can.manageSettings && !dirty.value && !member.value) {
    const key = url.value
    const result = await api.get(key)
    if (key === url.value && !result.editable) hydrate(result)
  }
})
async function switchEnv(x) {
  if (await leave()) {
    tab.value = tabs[0]
    env.value = x
    await router.replace({ query: { ...route.query, env: x } })
  }
}
function open(c, type) {
  initialType.value = type
  item.value = c
  editor.value = true
}
async function apply(x) {
  const cards = [...draft.value.cards], i = cards.findIndex(c => c.id===x.id)
  if(i < 0) cards.push(x)
  else cards[i]=x
  if(await save({...draft.value,cards})) editor.value=false
}
async function remove(c) {
  if(await ask('确认移除「'+c.name+'」？成员视图将同步更新。'))
    await save({...draft.value,cards:draft.value.cards.filter(x => x.id!==c.id)})
}
async function preview() {
  busy.value = true
  try {
    member.value = await api.post(url.value + '/preview', { data: draft.value })
    if (tab.value === plan) tab.value = tabs[0]
  } finally {
    busy.value = false
  }
}
async function save(payload = draft.value) {
  if (!edit.value || busy.value) return false
  const key=url.value, snapshot=snap.value
  busy.value=true
  try {
    const result=await api.put(key,{revision:snapshot.revision,publish:true,data:payload})
    if(key!==url.value || snapshot!==snap.value) return false
    hydrate(result)
    member.value=null
    changed()
    ElMessage.success('已保存，成员视图已同步')
    return true
  } finally {
    busy.value=false
  }
}
async function saveArchitecture(values) {
  Object.assign(draft.value, values)
  await save()
}
async function restore(ver) {
  if (!(await ask('恢复版本 #'+ver+' 并同步更新成员视图？当前版本仍会保留在历史记录中。'))) return
  const key=url.value
  const result=await api.get(key,{draft:true,version:ver})
  if(key===url.value && result.data && await save(normalizeResource(result.data))) history.value=false
}
async function adopted(next) {
  if(!await save(next)) return
  tab.value = tabs[0]
  document.querySelector('.resourceTabs')?.scrollIntoView({ block: 'nearest' })
}
const install = [
  ['setup', '搭建与启动顺序'],
  ['verify', '验证与测试命令'],
  ['guide', '项目手册与仓库说明']
]
</script>
<template>
  <Page class="resourceLayout" title="项目资源" caption="查看当前环境的配置、技术选型与部署路径。">
    <template #actions>
      <el-select :model-value="env" aria-label="资源环境" style="width: 130px" :disabled="busy" @change="switchEnv">
        <el-option label="生产环境" value="prod" /><el-option label="测试环境" value="test" /><el-option
          label="开发环境"
          value="dev" />
      </el-select>
    </template>
    <div class="res resourcePage" v-loading="loading || busy">
      <template v-if="snap">
        <div class="resourceTabs line">
          <div class="actions">
            <button v-for="name in tabs" :key="name" :class="{ active: tab === name }" @click="tab = name">
              {{ name }}
            </button>
          </div>
          <el-button
            v-if="edit && [plan, tabs[0]].includes(tab)"
            plain
            size="small"
            class="planBtn"
            @click="tab = tab === plan ? tabs[0] : plan"
            >{{ tab === plan ? '返回资源与技术' : '选型助手' }}</el-button
          >
        </div>
        <div v-if="member" class="line notice">成员预览<el-button @click="member = null">返回编辑</el-button></div>
        <div v-if="edit" class="line toolbar">
          <span class="hint">{{
            dirty
              ? '尚未保存'
              : snap.revision
                ? (Number(snap.published) ? '已同步' : '历史草稿，保存后将同步可见内容') + ' · ' + snap.updated.slice(0, 16).replace('T', ' ')
                : '确认保存后，成员可见的内容自动更新'
          }}</span>
          <div class="actions">
            <el-dropdown trigger="click"
              ><el-button text>更多操作 ▾</el-button
              ><template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item @click="preview">成员预览</el-dropdown-item>
                  <el-dropdown-item :disabled="!snap.history?.length" @click="history = true"
                    >版本记录</el-dropdown-item
                  >
                  <el-dropdown-item
                    :disabled="checklist.length === 1"
                    @click="downloadCsv('资源采购清单-' + env, checklist)"
                    >导出采购清单</el-dropdown-item
                  >
                </el-dropdown-menu></template
              ></el-dropdown
            >
            <el-button v-if="dirty || (snap.revision && !Number(snap.published))" type="primary" @click="save()">保存更改</el-button>
          </div>
        </div>
        <ResourcePlanner v-if="edit && tab === plan && trial" :data="trial" @done="adopted" />
        <template v-else-if="tab === tabs[0]">
          <div class="line sectionHead">
            <h3>{{ host && host.state !== '已到位' ? '推荐配置' : '资源配置' }}</h3>
            <div v-if="edit" class="actions">
              <el-button v-for="type in ['服务器公网 IP', '项目访问地址']" :key="type" link type="primary"
                @click="open(null, type)">＋ {{ type }}</el-button>
              <el-button link type="primary" @click="open(null)">＋ 登记资源</el-button>
            </div>
          </div>
          <div class="cards" v-if="cards.length">
            <article v-for="c in cards" :key="c.id" class="box" :class="{ decision: c.type === '主机' }">
              <div class="line">
                <div class="actions">
                  <el-icon class="resourceIcon" :size="18"
                    ><component
                      :is="
                        {
                          '服务器公网 IP': 'Connection',
                          项目访问地址: 'Link',
                          主机: 'Monitor',
                          域名: 'Link',
                          静态资源: 'FolderOpened',
                          反向代理: 'Connection',
                          数据盘: 'FolderOpened',
                          安全: 'Lock',
                          公网: 'Connection'
                        }[c.type] || 'Box'
                      "
                  /></el-icon>
                  <h3>{{ c.name }}</h3>
                  <span class="stage" :class="{ order: c.state === '待采购' }">{{ c.state }}</span
                  ><small v-if="edit && !c.visible">仅管理者</small>
                </div>
                <div class="actions" v-if="edit">
                  <el-button link type="primary" @click="open(c)">编辑</el-button
                  ><el-button link aria-label="移除资源" @click="remove(c)">移除</el-button>
                </div>
              </div>
              <p v-if="c.summary" class="hint">{{ c.summary }}</p>
              <dl class="facts" v-if="info(c).length">
                <div v-for="f in info(c)" :key="f.label" :class="{ wide: f.label === '域名' || value(f).length > 22 }">
                  <dt>{{ keyTitle(f) }}</dt>
                  <dd>
                    <a v-if="link(c, f)" :href="link(c, f)" target="_blank" rel="noopener noreferrer"
                      >{{ value(f) }} ↗</a
                    ><template v-else>{{ value(f) }}</template>
                  </dd>
                </div>
              </dl>
            </article>
          </div>
          <el-empty
            v-else
            :image-size="64"
            :description="edit ? '已有资源可直接登记，未定型时使用选型助手' : '该环境暂无可见资源'" />
          <div class="line sectionHead">
            <h3>技术选型</h3>
            <div v-if="edit" class="actions">
              <input hidden ref="excel" type="file" accept=".xlsx" @change="importExcel" />
              <el-button type="primary" link icon="Upload" :loading="importing" @click="excel.click()">导入 Excel</el-button>
              <el-button type="primary" link @click="editTech">维护技术环境</el-button>
            </div>
          </div>
          <TechnologyTable v-if="view.technologies?.length" :items="view.technologies" :categories="snap.technologyCategories" />
          <p v-else-if="edit" class="hint">可导入 .xlsx，按分类、技术模块和各平台选型识别。确认导入后自动同步给成员。</p>
          <h4 v-if="view.services.length && view.technologies?.length">运行环境与依赖</h4>
          <div class="stack" v-if="view.services.length">
            <div v-for="s in view.services" :key="s.name">
              <b>{{ s.name }} {{ s.version }}</b
              ><small>{{ s.mode }} {{ s.note }}</small>
            </div>
          </div>
          <div v-else-if="!view.technologies?.length && !edit" class="hint">该环境尚未登记技术选型</div>
          <details v-if="install.some(([key]) => view[key]) || (edit && repos.length)">
            <summary>开发环境与验证说明</summary>
            <template v-for="[k, title] in install" :key="k"
              ><div class="techLine" v-if="view[k]">
                <b>{{ title }}</b
                ><span>{{ view[k] }}</span>
              </div></template
            >
            <div v-if="edit && repos.length" class="techLine">
              <b>关联仓库</b><span>{{ repos.map((r) => r.repo).join(' · ') }}</span>
            </div>
          </details>
        </template>
        <ResourceArchitecture
          v-else-if="tab === tabs[1]"
          :data="view"
          :edit="edit"
          @update="saveArchitecture" />
        <DeliveryFlow v-else :key="env" />
        <el-dialog v-if="incoming && edit" :model-value="true" title="预览技术选型" width="min(1080px,96vw)"
          top="5vh" :close-on-click-modal="false" @close="incoming=null">
          <p>共 {{ incoming.length }} 项，新增 {{ incoming.length-matches }} 项，更新 {{ matches }} 项。相同应用端、分类和模块的内容会整行替换，其余模块保留。确认后成员立即可见。</p>
          <div style="max-height:59vh;overflow:auto">
            <TechnologyTable :items="incoming" :categories="snap.technologyCategories" :existing="existing" />
          </div>
          <template #footer><el-button @click="incoming=null">取消</el-button>
            <el-button type="primary" :loading="busy" @click="applyExcel">确认导入并保存</el-button></template>
        </el-dialog>
        <el-dialog
          v-if="tech && edit"
          :model-value="true"
          @close="tech = null"
          title="技术与环境"
          width="min(1080px,96vw)"
          top="5vh">
          <div class="res" style="max-height: 66vh; overflow: auto">
            <TechnologyTable v-model:items="tech.technologies" :categories="snap.technologyCategories" manage />
            <details><summary>运行环境与依赖</summary>
            <ResourceServices edit :items="tech.services" />
            <div v-for="[k, title] in install" :key="k">
              <h4>{{ title }}</h4>
              <Choice :label="title" v-model="tech[k]" :options="installOptions[k]" :limit="4000" />
            </div>
            </details>
          </div>
          <template #footer
            ><el-button @click="tech = null">取消</el-button
            ><el-button type="primary" :loading="busy" @click="updateTech">保存技术环境</el-button></template
          ></el-dialog
        >
        <ResourceEditor v-if="editor && edit" :item="item" :initial-type="initialType" :cards="cards" @apply="apply" @close="editor = false" />
        <el-dialog v-model="history" title="最近 30 个版本" width="min(600px,95vw)">
          <div class="line" v-for="x in snap.history" :key="x.revision">
            #{{ x.revision }}　{{ Number(x.published) ? '已同步' : '历史草稿' }}　{{ String(x.created_at).slice(0, 19)
            }}<el-button link type="primary" @click="restore(x.revision)">载入编辑区</el-button>
          </div>
        </el-dialog>
      </template>
      <el-empty v-else-if="!loading" description="无法读取当前环境，请检查项目权限"
        ><el-button @click="load">重新加载</el-button></el-empty
      >
    </div>
  </Page>
</template>
<style>
.delivery-page.resourceLayout > header {
  margin-bottom: 4px;
}
.res {
  color: var(--el-text-color-primary);
  line-height: 1.65;
  font-size: 14px;
  overflow-wrap: anywhere;
}
.res.resourcePage {
  min-height: 300px;
  padding-bottom: 34px;
}
.res .line,
.res .actions,
.res .resourceTabs {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.res .actions .el-button + .el-button {
  margin-left: 0;
}
.res .line {
  justify-content: space-between;
}
.res .hint,
.res small {
  color: var(--el-text-color-regular);
  font-size: 13px;
}
.res .warn {
  color: var(--el-color-danger);
}
.res .resourceTabs {
  padding: 4px 0 0;
  border-bottom: 1px solid var(--el-border-color);
  margin-bottom: 10px;
}
.res .resourceTabs > .actions {
  gap: 4px 22px;
}
.res .resourceTabs button:not(.el-button) {
  padding: 10px 0 12px;
  border: 0;
  background: none;
  border-bottom: 3px solid transparent;
  font: inherit;
  color: var(--el-text-color-regular);
  cursor: pointer;
}
.res .resourceTabs button.active:not(.el-button) {
  color: var(--el-color-primary);
  border-color: currentColor;
  font-weight: 600;
}
.res .resourceTabs > .el-button {
  margin-bottom: 8px;
}
.res h3 {
  font-size: 17px;
  margin: 3px 0 8px;
}
.res h4 {
  font-size: 15px;
  margin: 17px 0 10px;
}
.res .box {
  border: 1px solid var(--el-border-color);
  border-radius: 12px;
  padding: 18px;
  min-width: 0;
  background: var(--el-bg-color);
}
.res .cards {
  display: grid;
  gap: 14px;
  margin: 12px 0;
}
.res .stage {
  font-size: 12px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  padding: 2px 8px;
  border-radius: 4px;
}
.res .stage.order {
  background: var(--el-color-warning-light-9);
  color: #965306;
}
.res .cards .actions h3 {
  margin: 0;
}
.res .formGrid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(200px, 100%), 1fr));
  gap: 12px 16px;
  margin: 14px 0;
}
.res label:not(.el-checkbox, .el-switch) {
  display: grid;
  gap: 4px;
  color: var(--el-text-color-regular);
  font-size: 13px;
}
.res .el-input-number,
.res .el-date-editor.el-input {
  width: 100%;
  min-width: 0;
}
.res .el-input-number .el-input__inner {
  text-align: left;
}
.res .specRow {
  display: grid;
  gap: 10px;
  padding: 8px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: 13px;
}
.res .specRow {
  grid-template-columns: minmax(92px, 26%) 1fr;
}

.res summary {
  cursor: pointer;
  color: var(--el-color-primary);
  font-size: 14px;
}
.res details {
  margin: 12px 0 2px;
}
.res .copy {
  background: var(--el-fill-color-lighter);
  padding: 12px;
  border-radius: 6px;
  white-space: pre-wrap;
  font: inherit;
}

.res .resourceTabs .planBtn.el-button {
  background: var(--el-bg-color) !important;
  color: var(--el-color-primary-dark-2) !important;
  border: 1px solid var(--el-color-primary-light-5) !important;
}
.res .resourceTabs .planBtn.el-button:hover {
  background: var(--el-color-primary-light-9) !important;
}
.res .toolbar + .sectionHead {
  margin-top: 0;
}
.res .toolbar {
  margin-bottom: 6px;
}
.res .notice {
  margin-bottom: 14px;
}
.res .sectionHead {
  margin: 14px 0 8px;
}
.res .sectionHead h3 {
  margin: 0;
}
.res .cards {
  grid-template-columns: repeat(auto-fit, minmax(min(315px, 100%), 1fr));
  align-items: stretch;
}
.res .decision {
  grid-column: 1/-1;
  background: linear-gradient(120deg, var(--el-color-primary-light-9), var(--el-bg-color));
  border-color: var(--el-color-primary-light-7);
}
.res .facts,
.res .stack {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(135px, 100%), 1fr));
  gap: 15px;
  margin: 15px 0 0;
}
.res .facts dt {
  font-size: 12px;
  color: var(--el-text-color-regular);
}
.res .facts dd {
  margin: 2px 0 0;
  font-size: 15px;
  font-weight: 550;
}
.res .resourceIcon {
  color: var(--el-color-primary-dark-2);
}
.res .stack {
  grid-template-columns: repeat(auto-fit, minmax(min(180px, 100%), 1fr));
  gap: 10px;
  margin: 10px 0 20px;
}
.res .stack > div {
  padding: 11px 15px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
}
.res .stack small {
  display: block;
}
.res .techLine {
  display: grid;
  grid-template-columns: 150px 1fr;
  padding: 12px 0;
  white-space: pre-wrap;
  border-bottom: 1px solid var(--el-border-color-light);
}
.res .facts dd a {
  color: var(--el-color-primary-dark-2);
  text-decoration: none;
}
.res .facts dd a:hover {
  text-decoration: underline;
}
.res .facts .wide {
  grid-column: 1/-1;
}
.res .cards .box:not(.decision) .facts {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 9px 15px;
}
.res .cards .box:not(.decision) dd {
  font-size: 14px;
}
.res .cards .box h3 {
  font-size: 15px;
}
.res .cards .box {
  padding: 15px 17px;
}
.res .cards .decision .hint {
  margin: 5px 0;
}
.res .cards .decision dd {
  font-size: 17px;
}
.res .cards .box .line {
  gap: 4px;
}
.res .stage {
  white-space: nowrap;
  color: var(--el-color-primary-dark-2);
}
.res .stack small {
  font-size: 12px;
  margin-top: 2px;
}
.res.resourcePage label,
.res .formGrid label,
.res .pair label {
  min-width: 0;
}
@media (max-width: 730px) {
  .res .resourceTabs > .actions {
    gap: 2px 13px;
  }
  .res .techLine,
  .res .formGrid {
    grid-template-columns: 1fr;
  }
  .res .box {
    padding: 12px;
  }
  .res .facts {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
