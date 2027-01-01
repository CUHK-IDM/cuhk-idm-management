<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { get, post } from '@/api/http'
import EventBrief from './EventBrief.vue'
import MeetingPicker from './MeetingPicker.vue'
import { meetingForm, supplement } from './meetingOriginals'

const root = '/api/meeting-import/projects'
const route = useRoute()
const query = ref(String(route.query.project || ''))
const target = ref(null)
const candidates = ref([])
const rows = ref([])
const busy = ref(false)
const problem = ref('')
const pasted = ref('')
const fileInput = ref(null)
const outcome = ref('')
const types = { MEETING: '会议', TRAINING: '培训', REVIEW: '评审' }
const pending = computed(() => rows.value.filter(r => r.include &&
  (r.status === '可发布' || (r.status === '已登记' && r.id && r.files.length))))
function pick(row,files){
  row.files=files
  row.key=crypto.randomUUID()
  if(row.status==='已登记') row.include=!!files.length
}
const description = e => e?.data?.errors?.[0]?.message || e?.message || '请检查登录状态及项目权限后重试'
function clear() {
  candidates.value = []
  target.value = null
  problem.value = outcome.value = pasted.value = ''
  rows.value = []
}
async function match() {
  if (busy.value || !query.value.trim()) return
  clear()
  busy.value = true
  try {
    const { data } = await get(root, { params: { query: query.value.trim() } })
    if (data.matches.length === 1) target.value = data.matches[0]
    else if (data.matches.length) candidates.value = data.matches
    else problem.value = '没有匹配的可录入项目，请核对名称、编号和成员身份。'
  } catch (err) {
    problem.value = description(err)
  } finally {
    busy.value = false
  }
}
function choose(item) {
  target.value = item
  candidates.value = []
}
onMounted(() => { if (query.value) match() })

function parse(raw) {
  const data = JSON.parse(raw.replace(/^\uFEFF/, ''))
  const events = Array.isArray(data) ? data : [data]
  if (!events.length || events.length > 50) throw Error('每批可录入 1 至 50 场。')
  return events.map(item => {
    const { status, ...event } = item
    if ((status && status !== 'LOCAL_ONLY') || !Object.hasOwn(types, event.eventType) ||
      !/^[0-9a-f]{64}$/.test(event.sourceKey) || !event.name || !event.date || !event.summary ||
      Object.entries(event).some(([k,v]) => !['sourceKey','date','eventType','name','summary','notes'].includes(k) || typeof v !== 'string'))
      throw Error('请使用技能生成的纪要 JSON，不要选择原件。')
    return event
  })
}
async function preview(file) {
  if (!target.value || busy.value) return
  rows.value = []
  outcome.value = problem.value = ''
  busy.value = true
  try {
    if (file && (file.size > 1024 * 1024 || !file.name.toLowerCase().endsWith('.json'))) throw Error('请选择 1 MB 以内的 JSON 文件。')
    const events = parse(file ? await file.text() : pasted.value)
    const project = target.value.id
    const seen = new Set()
    for (const event of events) {
      const row = { event, include: false, sameDay: [], files: [], invalid: false, key: crypto.randomUUID() }
      const label = event.date + '/' + event.name.trim().toLowerCase()
      if (seen.has(event.sourceKey) || seen.has(label)) row.status = '本批重复'
      else {
        const { data } = await post(root + '/' + project + '/events?preview=true', event)
        if (data.projectId !== project || !['DUPLICATE','PREVIEW'].includes(data.status)) throw Error('预览目标不符，请重新选择项目。')
        row.sameDay = data.sameDay
        row.id = data.existingEventId
        row.existingName = data.existingName
        row.status = data.status === 'DUPLICATE' ? '已登记' : '可发布'
        row.include = row.status === '可发布' && !row.sameDay.length
        seen.add(event.sourceKey)
        seen.add(label)
      }
      rows.value.push(row)
    }
    pasted.value = ''
  } catch (e) {
    rows.value = []
    problem.value = e instanceof SyntaxError ? '文件内容不是有效的 JSON。' : description(e)
  } finally {
    busy.value = false
    if (fileInput.value) fileInput.value.value = ''
  }
}
async function publish() {
  if (busy.value || !pending.value.length || rows.value.some(r=>r.invalid)) return
  const project = target.value.id
  const url = root + '/' + project
  const batch = pending.value
  busy.value = true
  outcome.value = problem.value = ''
  try {
    for (const row of batch) {
      try {
        if (row.status==='已登记') {
          const stored=await supplement(project,row.id,row.files)
          row.folder=stored.folderId
          row.message='新增 '+stored.added+' 份，跳过重复 '+stored.skipped+' 份'
          row.status='已核对原件'
          continue
        }
        const body=row.files.length ? meetingForm(row.files,row.event) : row.event
        const {data} = await post(url + '/events?preview=false', body, {headers:{'Idempotency-Key':row.key}})
          .catch(e => {
            if (e.status && e.status < 500) throw e
            return get(url + '/receipts/' + row.key)
          })
        if (data.projectId !== project || data.requestId !== row.key || !data.eventId || data.status !== 'EVENT_PUBLISHED')
          throw Error('未收到有效回执，请重新查重。')
        if(row.files.length && !data.folderId) throw Error('请在知识库核对原件。')
        row.status = '已发布'
        row.id = data.eventId
        row.folder=data.folderId
        if(row.folder) row.message='目录内共 '+data.archived+' 份文件'
      } catch(e) {
        if (e.status === 409) row.status = '重复或冲突'
        else {
          problem.value = '已暂停，请核对「' + row.event.name + '」。' + description(e)
          break
        }
      }
    }
    const checked=rows.value.filter(r=>r.status==='已核对原件').length
    outcome.value = '已发布 ' + rows.value.filter(r=>r.status==='已发布').length + ' / ' + rows.value.length + ' 场' +
      (checked ? ' · 已核对 '+checked+' 场原件' : '')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <main class="import-page">
    <header><div><h1>会议纪要同步</h1><p>会议、培训和评审将同时出现在项目时间线和迭代大事记。</p></div>
      <router-link to="/projects">我的项目</router-link>
    </header>
    <section>
      <h2>选择项目</h2>
      <form @submit.prevent="match">
        <el-input v-model="query" :disabled="busy" maxlength="150" clearable placeholder="输入项目名称、代号或编号" @input="clear" />
        <el-button native-type="submit" type="primary" :disabled="busy || !query.trim()">查找项目</el-button>
      </form>
      <template v-if="candidates.length">
        <p>找到多个项目，请按代号或编号选择。</p>
        <button class="option" v-for="item in candidates" :key="item.id" @click="choose(item)">{{ item.name }} · {{ item.code }} · {{ item.id }}</button>
      </template>
      <div class="resolved" v-if="target"><strong>{{ target.name }}</strong>　{{ target.code }}　{{ target.id }}</div>
    </section>
    <section v-if="target">
      <h2>导入纪要</h2>
      <p>选择 $management-events 整理的 JSON，再按场次添加会议原件。发布后自动存入「知识库 → 会议交流 → 日期 会议主题」。</p>
      <input type="file" hidden accept=".json" ref="fileInput" aria-label="纪要 JSON 文件" @change="e=>e.target.files[0] && preview(e.target.files[0])" />
      <el-button @click="fileInput.click()" :disabled="busy">选择纪要 JSON</el-button>
      <details><summary>粘贴 JSON</summary>
        <el-input type="textarea" placeholder="粘贴技能生成的 JSON" :rows="4" v-model="pasted" :disabled="busy" @input="rows=[]; outcome=''" />
        <el-button @click="preview()" :disabled="busy || !pasted.trim()">预览并查重</el-button>
      </details>
    </section>
    <p v-if="problem" role="alert">{{ problem }}</p>
    <section v-if="rows.length">
      <div class="toolbar"><h2>{{ outcome || '核对场次' }}</h2>
        <el-button type="primary" :loading="busy" :disabled="!pending.length || rows.some(r=>r.invalid)" @click="publish">发布 {{ pending.length }} 场</el-button>
      </div>
      <p>原件对知识库读者可见，包括有阅读权限的访客。支持 PDF、Word、PPTX、XLSX、图片（PNG、JPG）、TXT、MD。每场最多 20 份、共 45 MB。</p>
      <article v-for="r in rows" :key="r.key">
        <div class="meta">{{ r.event.date }}　{{ types[r.event.eventType] }}　{{ r.status }} <span v-if="r.id"> · 事件编号 {{ r.id }}</span></div>
        <h3>{{ r.event.name }}</h3>
        <EventBrief :text="[r.event.summary,r.event.notes].filter(Boolean).join('\n')" />
        <template v-if="r.status==='可发布' || (r.status==='已登记' && r.id)">
          <MeetingPicker :files="r.files" :title="r.event.name" :disabled="busy" @change="pick(r,$event)" @invalid="r.invalid=$event"/>
          <small v-if="r.status==='已登记'">已匹配「{{ r.existingName }}」，选择文件后仅补传原件，不改动原有纪要。</small>
          <small v-else-if="!r.files.length">尚未选择原件，发布时仅保存摘要。</small>
        </template>
        <aside v-else-if="r.status==='已登记'">无法唯一匹配，请在会议详情中核实后补传原件。</aside>
        <div v-if="r.folder" class="resolved">{{ r.message }}　
          <router-link :to="{name:'Knowledge',params:{projectId:target.id},query:{folder:r.folder}}">打开知识库目录 ↗</router-link>
        </div>
        <aside v-if="r.status==='可发布' && r.sameDay.length">同日已登记 {{ r.sameDay.map(d=>d.name).join('、') }}。请核对场次。</aside>
        <el-checkbox v-if="r.status==='可发布'" :disabled="busy" v-model="r.include">{{ r.sameDay.length ? '已核对为同日不同场次，纳入发布' : '纳入发布' }}</el-checkbox>
      </article>
    </section>
    <p role="status" v-if="busy">正在核对项目和场次…</p>
  </main>
</template>
<style scoped>
.import-page{max-width:850px;margin:0 auto;padding:32px 18px 64px;color:var(--el-text-color-primary);line-height:1.65;overflow-wrap:anywhere}
header,.toolbar,form{display:flex;align-items:center;justify-content:space-between;gap:12px}
header,.toolbar{flex-wrap:wrap}
h1,h2,h3,p{margin:0}
h1{font-size:24px}h2{font-size:17px}h3{font-size:16px;margin-bottom:8px}
a,summary,.meta{color:var(--el-color-primary);cursor:pointer}
.meta{font-size:13px;cursor:default}
p{font-size:14px;color:var(--el-text-color-secondary);margin:6px 0 12px}
section{margin-top:18px;border:1px solid var(--el-border-color-lighter);background:var(--el-bg-color);border-radius:14px;padding:20px}
form,details,summary,.resolved,.option{margin-top:12px}
.resolved,.option{padding:10px 14px;background:var(--el-color-primary-light-9);border-radius:8px;color:var(--el-text-color-primary)}
.option{display:block;width:100%;text-align:left;cursor:pointer;border:1px solid var(--el-border-color-lighter)}
article{border-top:1px solid var(--el-border-color-light);margin-top:16px;padding-top:16px;color:var(--el-text-color-regular);font-size:14px}
aside,[role=alert]{padding:10px;background:var(--el-color-warning-light-9);margin-top:12px;color:#95580b}
details .el-button{margin-top:10px}
</style>
