<script setup>
// 我的任务（9.6）：今天要处理什么、手上有什么、在等谁。
import { ref, computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import Page from '@/delivery/Layout.vue'
import { useFinishGeneral } from './finishGeneral'
import ActivityFeed from './ActivityFeed.vue'
import MyProgress from './MyProgress.vue'
import { api, useLive, useMe, STATUS, taskStep, taskSteps, isGeneral, flags, day, full, ago, plain, ROLE, codeLabel } from './core'
import store from '@/modules/store'
const route = useRoute()
const router = useRouter()
const p = route.params.projectId
const me = useMe()
const testing = computed(() => me.value.menus.includes('cases'))
const data = ref(null)
const bucket = ref('')
const historyTab = ref('tasks')
const showProgress = computed(() => bucket.value === 'completed' && historyTab.value === 'progress')
function selectBucket(key) {
  historyTab.value = 'tasks'
  bucket.value = bucket.value === key ? '' : key
}
async function load() {
  data.value = await api.get('/projects/' + p + '/my-work')
}
load()
useLive(load)
const { finish, finishing } = useFinishGeneral(load)
const BUCKETS = [
  ['todo', '今天要处理', '被打回、已延期或今天到期', 'danger'],
  ['doing', '我在做', '我负责或协助的未完成任务', 'primary'],
  ['test', '待我测试', '分配给我的待测试和测试中任务', 'purple'],
  ['archive', '待我归档', '测试已通过，等待归档', 'success'],
  ['waiting', '等待他人', '已确认完成，等待测试或归档', 'info'],
  ['completed', '已完成', '查看完成任务与我的进展', 'success']
]
const visibleBuckets = computed(() =>
  BUCKETS.filter(([k]) => testing.value || !['test','archive','waiting'].includes(k))
    .filter(([k]) => (k === 'archive' ? me.value.can?.pm : k === 'test' ? me.value.can?.tester || count(k) : true))
    .map(([k, name, tip, color]) => [k, name, k === 'todo' && !testing.value ? '已延期或今天到期' : tip, color])
)
const count = (k) => k === 'completed' ? data.value?.completed?.length || 0 : (data.value?.tasks || []).filter((t) => t.buckets.includes(k)).length
const shown = computed(() => bucket.value === 'completed' ? data.value.completed : (data.value?.tasks || []).filter((t) => (bucket.value ? t.buckets.includes(bucket.value) : !t.buckets.every((b) => b === 'waiting'))))
const waiting = computed(() => (bucket.value ? [] : (data.value?.tasks || []).filter((t) => t.buckets.every((b) => b === 'waiting'))))
const hello = computed(() => {
  const h = new Date().getHours()
  return (h < 11 ? '早上好' : h < 13 ? '中午好' : h < 18 ? '下午好' : '晚上好') + '，' + (store.get('user')?.nickname || '')
})
// 14 天日程
const days = computed(() => Array.from({ length: 14 }, (_, i) => dayjs().startOf('day').add(i, 'day')))
const onDay = (d) => {
  const out = []
  for (const t of data.value?.tasks || []) {
    if (t.due_time && dayjs(t.due_time).isSame(d, 'day') && t.buckets.some(k => ['doing','test','archive'].includes(k))) {
      const prefix = t.buckets.includes('test') ? '测试 · ' : t.buckets.includes('archive') ? '归档 · ' : ''
      out.push({ kind: 'due', t, text: prefix + t.name })
    }
    for (const n of t.nodes || []) if (!n.done_at && dayjs(n.planned_date).isSame(d, 'day')) out.push({ kind: 'node', t, text: n.name })
  }
  for (const r of data.value?.requirements || []) if (r.design_due && dayjs(r.design_due).isSame(d, 'day')) out.push({ kind: 'req', r, text: r.name })
  return out
}
const overdueCount = computed(() => (data.value?.tasks || []).filter((t) => t.overdue_days > 0 && t.participant).length)
// 主要动作
function main(t) {
  const self = me.value.userId
  if (t.direct_finish && t.participant) return t.blocked ? ['查看阻塞',''] : ['完成任务', 'finish']
  if (t.status === 'TODO' && t.participant) return ['开始任务', 'start']
  if (t.status === 'DEV' && t.participant) return [t.case_count ? '确认完成' : '查看（缺用例）', t.case_count ? 'complete' : '']
  if (t.status === 'WAIT_TEST' && t.tester_id === self) return ['开始测试', 'startTest']
  if (t.status === 'TESTING' && t.tester_id === self) return ['录入结果', 'test']
  if (t.status === 'WAIT_ARCHIVE' && me.value.can?.pm) return ['归档', 'archive']
  return ['查看', '']
}
const open = (t, intent) => router.replace({ query: { ...route.query, task: t.id, ...(intent ? { intent } : {}) } })
const step = taskStep
const nodeText = (t) => {
  const next = (t.nodes || []).find((n) => !n.done_at)
  return next ? '下一节点：' + next.name + '（' + day(next.planned_date) + '）' : ''
}
const role = (t) => {
  const self = me.value.userId
  if (testing.value && t.participant && t.tester_id === self) return '开发与自测'
  if (t.owner_id === self) return '负责'
  if ((t.collaborator_ids || []).includes(self)) return '协助'
  if (testing.value && t.tester_id === self) return '测试'
  return ''
}
</script>
<template>
  <Page :title="hello" :caption="data ? '你在本项目的角色：' + ((data.roles || []).filter(r => testing || r!=='TEST') .map((r) => ROLE[r]).join('、') || '成员') + (overdueCount ? '。有 ' + overdueCount + ' 项任务已延期，请优先处理' : '') : ''">
    <div v-if="data">
      <div class="buckets">
        <div v-for="[k, name, tip, color] in visibleBuckets" :key="k" class="bucket" :class="[color, { on: bucket === k }]" role="button" tabindex="0" :title="tip" @click="selectBucket(k)" @keydown.enter="selectBucket(k)">
          <div class="bn">{{ name }}</div>
          <div class="bv">{{ count(k) }}<small v-if="k === 'completed'"> 项 · {{ data.progressCount }} 条进展</small></div>
          <div class="bt">{{ tip }}</div>
        </div>
      </div>

      <section v-if="data.requirements.length && !bucket" class="delivery-card reqs">
        <h3>需求待办</h3>
        <div v-for="r in data.requirements" :key="r.id" class="rq" @click="router.push('/projects/' + p + '/requirements/' + r.id + '?tab=design')">
          <el-tag size="small" :type="r.todo === 'DESIGN' ? 'warning' : 'danger'">{{ r.todo === 'DESIGN' ? '编写设计' : '评审设计' }}</el-tag>
          <span class="rn">{{ codeLabel(r.code, 'REQUIREMENT') }} {{ r.name }}</span>
          <span v-if="r.design_due" class="muted" :class="{ late: r.design_due && dayjs(r.design_due).isBefore(dayjs()) }">设计截止 {{ full(r.design_due) }}</span>
        </div>
      </section>

      <section v-if="bucket !== 'completed'" class="delivery-card">
        <h3>未来两周</h3>
        <div class="days">
          <div v-for="d in days" :key="d.valueOf()" class="dc" :class="{ we: d.day() === 0 || d.day() === 6, today: d.isSame(dayjs(), 'day') }">
            <div class="dh">{{ d.isSame(dayjs(), 'day') ? '今天' : d.format('M/D') }}<small>{{ '日一二三四五六'[d.day()] }}</small></div>
            <div v-for="(it, i) in onDay(d)" :key="i"
                 class="di" :class="it.kind" :title="it.t ? codeLabel(it.t.code) + ' · ' + it.text : it.text"
                 @click="it.t ? open(it.t) : router.push('/projects/' + p + '/requirements/' + it.r.id)">
              <i v-if="it.kind === 'due'" class="di-dot" :style="{ background: STATUS[it.t?.status]?.color }" />
              <i v-else-if="it.kind === 'node'" class="di-diamond" />
              <i v-else class="di-req" />
              <span v-if="it.kind === 'due'"><strong>{{ codeLabel(it.t.code).split('-').pop() }}</strong>{{ it.text }}</span>
              <span v-else>{{ it.text }}</span>
            </div>
          </div>
        </div>
      </section>

      <div v-if="bucket === 'completed'" class="history-switch">
        <el-radio-group v-model="historyTab" aria-label="个人工作记录">
          <el-radio-button value="tasks">完成任务 · {{ count('completed') }}</el-radio-button>
          <el-radio-button value="progress">我的进展 · {{ data.progressCount }}</el-radio-button>
        </el-radio-group>
        <span class="muted">{{ showProgress ? '含进行中任务，按提交时间排序。不统计评论、已撤回进展及取消的任务。' : !testing ? '统计本人负责或协助的已完成任务，每项只计一次。' : '已完成事务、已归档开发任务和本人已完成测试的任务，每项只计一次。' }}</span>
      </div>
      <MyProgress v-if="showProgress" :snapshot="data" @open="open" />
      <template v-else>
      <h3 v-if="bucket !== 'completed'" class="list-title">{{ bucket ? BUCKETS.find((b) => b[0] === bucket)[1] : '我的任务' }} <span class="muted">{{ shown.length }} 项</span></h3>
      <el-empty v-if="!shown.length" :description="bucket ? '这里没有任务' : '手上没有任务，可以休息一下'" :image-size="80" />
      <article v-for="t in shown" :key="t.id" class="tc" :class="{ returned: t.returned }" @click="open(t)">
        <div v-if="bucket === 'completed'" class="tc-main">
          <div class="tc-name">{{ codeLabel(t.code) }} · {{ t.name }}</div>
          <div class="tc-sub">我提交了 {{ t.progress_count }} 条进展<template v-if="t.last_submitted_at"> · 最近提交 {{ full(t.last_submitted_at) }}</template></div>
          <div v-if="t.tested_at" class="tc-sub">已完成 {{ t.rounds }} 轮测试 · 最近一次 {{ full(t.tested_at) }}</div>
          <div v-if="t.archived_at" class="tc-sub">{{ isGeneral(t) ? '事务已完成' : testing ? '任务已归档' : '任务已完成' }} · {{ full(t.archived_at) }}</div>
        </div>
        <template v-else>
        <div class="tc-main">
          <div class="tc-top">
            <span class="code">{{ codeLabel(t.code, 'TASK') }}</span>
            <span v-if="role(t)" class="role">{{ role(t) }}</span>
            <el-tag v-if="t.returned" size="small" type="danger" effect="dark">测试打回 · 第 {{ t.test_round }} 轮</el-tag>
            <el-tag v-for="f in flags(t)" :key="f.text" size="small" :type="f.type" effect="plain">{{ f.text }}</el-tag>
          </div>
          <div class="tc-name">{{ t.name }}</div>
          <div class="tc-sub">{{ isGeneral(t) ? '事务任务' : t.requirement_name || '内部开发' }} · {{ t.due_time ? '截止 ' + full(t.due_time) : '不限期' }}<template v-if="nodeText(t)"> · {{ nodeText(t) }}</template></div>
          <div v-if="t.last_progress" class="tc-last">最近进展（{{ t.last_progress.nickname }}，{{ ago(t.last_progress.created_at) }}）：{{ plain(t.last_progress.content).slice(0, 80) }}</div>
        </div>
        <div class="tc-side">
          <div class="steps" :title="STATUS[t.status]?.name">
            <template v-for="(s, i) in taskSteps(t)" :key="s[0]">
              <i :class="{ done: i < step(t), cur: i === step(t) }" />
              <b v-if="i < taskSteps(t).length - 1" :class="{ done: i < step(t) }" />
            </template>
          </div>
          <div class="sname" :style="{ color: STATUS[t.status]?.color }">{{ STATUS[t.status]?.name }}</div>
          <el-button :type="main(t)[1] ? 'primary' : ''" size="small" :loading="finishing.has(t.id)" @click.stop="main(t)[1]==='finish' ? finish(t) : open(t, main(t)[1])">{{ main(t)[0] }}</el-button>
        </div>
        </template>
      </article>
      </template>
      <template v-if="waiting.length">
        <h3 class="list-title">等待他人 <span class="muted">{{ waiting.length }} 项，已确认完成</span></h3>
        <article v-for="t in waiting" :key="t.id" class="tc slim" @click="open(t)">
          <div class="tc-main">
            <span class="code">{{ codeLabel(t.code, 'TASK') }}</span> {{ t.name }}
            <span class="muted"> · {{ STATUS[t.status]?.name }}{{ t.tester_name && t.status !== 'WAIT_ARCHIVE' ? '，测试人 ' + t.tester_name : '' }}</span>
          </div>
        </article>
      </template>

      <section v-if="bucket !== 'completed'" class="delivery-card activity">
        <h3>最近动态</h3>
        <ActivityFeed :items="data.activity" @open="open" />
      </section>
    </div>
    <div v-else v-loading="true" style="height: 300px" />
  </Page>
</template>
<style scoped>
.buckets { display: grid; grid-template-columns: repeat(auto-fit, minmax(170px, 1fr)); gap: 12px; margin-bottom: 16px; }
.bucket { border-radius: 10px; padding: 14px 16px; cursor: pointer; border: 2px solid transparent; background: var(--el-fill-color-light); transition: transform 0.1s; }
.bucket:hover { transform: translateY(-1px); }
.bucket.on { border-color: currentColor; }
.bucket.danger { color: var(--el-color-danger); background: var(--el-color-danger-light-9); }
.bucket.primary { color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
.bucket.purple { color: #7347c9; background: #7347c914; }
.bucket.success { color: #247347; background: var(--el-color-success-light-9); }
.bucket.info { color: var(--el-text-color-regular); }
.history-switch { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; margin: 20px 0 14px; }
.bv small { font-size: 13px; font-weight: 500; }
.bn { font-size: 13px; font-weight: 600; }
.bv { font-size: 30px; font-weight: 700; margin: 4px 0; }
.bt { font-size: 12px; opacity: 0.75; color: var(--el-text-color-secondary); }
h3 { font-size: 15px; margin: 0 0 12px; }
.list-title { margin: 18px 0 10px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; font-weight: normal; }
.late { color: var(--el-color-danger); }
.reqs .rq { display: flex; gap: 10px; align-items: center; padding: 6px; border-radius: 6px; cursor: pointer; }
.reqs .rq:hover { background: var(--el-fill-color-light); }
.rn { flex: 1; min-width: 0; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; font-size: 13px; }
.days { display: grid; grid-template-columns: repeat(14, minmax(0, 1fr)); gap: 4px; overflow-x: auto; }
.dc { min-width: 60px; background: var(--el-fill-color-lighter); border-radius: 6px; padding: 5px; min-height: 60px; }
.dc.we .dh { color: var(--el-text-color-secondary); }
.di.due { color: var(--el-text-color-regular); align-items: flex-start; }
.di.due strong { display: block; color: var(--el-text-color-primary); }
.di.due .di-dot { margin-top: 4px; }
.dc.today { background: var(--el-color-primary-light-9); outline: 1px solid var(--el-color-primary-light-5); }
.dh { font-size: 12px; font-weight: 600; margin-bottom: 4px; white-space: nowrap; }
.dh small { font-weight: normal; margin-left: 2px; color: var(--el-text-color-secondary); }
.di { display: flex; align-items: center; gap: 4px; font-size: 11px; padding: 2px 4px; border-radius: 3px; margin-bottom: 3px; cursor: pointer; background: var(--el-bg-color); overflow: hidden; }
.di:hover { background: var(--el-fill-color); }
.di span { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; flex: 1; min-width: 0; }
.di-dot { flex: none; width: 6px; height: 6px; border-radius: 50%; }
.di-diamond { flex: none; width: 6px; height: 6px; transform: rotate(45deg); border: 1.5px solid var(--el-color-primary); background: var(--el-bg-color); }
.di-req { flex: none; width: 6px; height: 6px; border-radius: 1px; background: var(--el-color-warning); }
.tc { display: flex; gap: 16px; border: 1px solid var(--el-border-color-lighter); border-radius: 10px; padding: 14px 16px; margin-bottom: 10px; background: var(--el-bg-color); cursor: pointer; transition: box-shadow 0.15s; }
.tc:hover { box-shadow: 0 2px 12px #0001; }
.tc.returned { border-left: 4px solid var(--el-color-danger); }
.tc.slim { padding: 9px 16px; font-size: 13px; }
.tc-main { flex: 1; min-width: 0; }
.tc-top { display: flex; gap: 6px; align-items: center; flex-wrap: wrap; font-size: 12px; }
.code { font-family: monospace; color: var(--el-text-color-secondary); }
.role { background: var(--el-fill-color); border-radius: 4px; padding: 0 6px; font-size: 12px; }
.tc-name { font-size: 15px; font-weight: 600; margin: 5px 0; }
.tc-sub { font-size: 12px; color: var(--el-text-color-secondary); }
.tc-last { font-size: 12px; color: var(--el-text-color-regular); margin-top: 6px; background: var(--el-fill-color-lighter); padding: 4px 8px; border-radius: 5px; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.tc-side { flex: none; width: 170px; display: flex; flex-direction: column; align-items: flex-end; justify-content: center; gap: 6px; }
.steps { display: flex; align-items: center; }
.steps i { width: 10px; height: 10px; border-radius: 50%; border: 2px solid var(--el-border-color); box-sizing: border-box; }
.steps i.done { background: var(--el-color-success); border-color: var(--el-color-success); }
.steps i.cur { border-color: var(--el-color-primary); background: var(--el-color-primary-light-7); }
.steps b { width: 16px; height: 2px; background: var(--el-border-color); }
.steps b.done { background: var(--el-color-success); }
.sname { font-size: 12px; font-weight: 600; }
.activity { margin-top: 18px; }
.bucket {border-radius:14px;box-shadow:0 2px 4px #182f4b05}
.bucket .bv {font-variant-numeric:tabular-nums}
.tc {padding:18px;border-radius:13px;border:1px solid var(--line);box-shadow:0 2px 6px #162b4405}
.tc .tc-last {padding:8px 11px;border-left:3px solid var(--el-color-primary-light-5);line-height:1.55}
.tc .tc-name {font-size:16px;line-height:1.5}
.activity h3 {margin-top:0}
@media (max-width: 760px) {
  .tc { flex-direction: column; }
  .tc-side { width: auto; flex-direction: row; align-items: center; justify-content: space-between; }
}
</style>
