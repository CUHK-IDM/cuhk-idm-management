<script setup>
import EventBrief from './EventBrief.vue'
import MeetingDocuments from './MeetingDocuments.vue'
import { ref, computed, nextTick, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import dayjs from 'dayjs'
import Page from '@/delivery/Layout.vue'
import SprintEdit from '@/components/sprint/SprintEdit.vue'
import { projectApi } from '@/api/project'
import SprintClose from './SprintClose.vue'
import MilestoneEditor from './MilestoneEditor.vue'
import { api, useMe, useLive, changed, loadOptions, loadMe } from './core'
import MilestoneFiles from './MilestoneFiles.vue'
import { timeline, kinds, managesEvents } from './milestones'
const me = useMe(),
  route = useRoute(),
  router = useRouter()
const p = route.params.projectId,
  project = '/projects/' + p,
  root = project + '/milestones'
const data = ref({ nodes: [], stories: [] }),
  loaded = ref(false),
  failed = ref(false),
  withdrawn = ref(false)
const records = computed(() => timeline(data.value)),
  sprints = computed(() => records.value.filter((n) => n.sprint))
const visible = computed(() => records.value.filter((n) => !n.hidden))
const hidden = computed(() => records.value.filter((n) => n.hidden))
const focus = computed(
  () =>
    visible.value.filter((n) => n.sprint).find((n) => n.state === '进行中') ||
    visible.value.filter((n) => n.sprint).find((n) => !n.actual_day && n.date >= data.value.today) ||
    visible.value.filter((n) => n.sprint).at(-1)
)
const active = ref(null),
  closing = ref(null),
  story = ref(null)
const icons = {
  MEETING: 'ChatDotRound',
  TRAINING: 'Reading',
  SIGNING: 'EditPen',
  REVIEW: 'View',
  MILESTONE: 'Flag',
  RELEASE: 'Promotion',
  OTHER: 'Calendar',
  SPRINT: 'Collection'
}
const photo = (id) => '/api' + root + '/photos/' + id
const format = (d) => (d ? dayjs(d).format('YYYY.MM.DD') : '待定')
const diff = (n) => (n.actual_day && n.plan_day ? dayjs(n.actual_day).diff(n.plan_day, 'day') : 0)
const tasks = (n) => router.push({ name: 'Tasks', query: { sprint: n.id } })
let request = 0
async function load() {
  const seq = ++request
  try {
    const who = await loadMe(p)
    if (!who || seq !== request) return
    if (!who.menus.includes('sprints')) return deny()
    const result = await api.get(root)
    if (seq === request) {
      data.value = result
      failed.value = false
    }
  } catch (error) {
    if (seq !== request) return
    if (error?.status === 403) return deny()
    failed.value = true
  } finally {
    if (seq === request) loaded.value = true
  }
}
function deny() {
  request++
  data.value = { nodes: [], stories: [] }
  withdrawn.value = false
  active.value = story.value = closing.value = null
  if (route.params.projectId === p && route.name === 'SprintList') router.replace(project + '/board')
}
async function refresh() {
  withdrawn.value = false
  active.value = story.value = closing.value = null
  changed()
  await Promise.all([load(), loadOptions(p, true)])
}
async function editSprint(n) {
  if (!me.value.can.manageSprints) return
  const { data: projectData } = await projectApi.getById(p)
  active.value = { id: n?.id, project: projectData }
}
async function remove(n) {
  if (
    !(await ElMessageBox.confirm('删除「' + n.name + '」？项目总览会同步移除此事件。', '删除事件', {
      type: 'warning'
    }).then(
      () => true,
      () => false
    ))
  )
    return
  await api.del(project + '/events/' + n.id)
  await refresh()
}
function restore(node) {
  story.value = node
  withdrawn.value = false
}
async function go(key) {
  await nextTick()
  document.getElementById('point-' + key)?.scrollIntoView({ block: 'center', behavior: 'smooth' })
}
watch(me, (who) => {
  if (who.userId && !who.menus.includes('sprints')) deny()
  if (!who.can.curateMilestones) {
    if (story.value?.sprint || !managesEvents(who)) story.value = null
    withdrawn.value = false
  }
  if (!who.can.manageSprints) active.value = closing.value = null
})
useLive(load)
load().then(() => {
  if (route.query.create) editSprint()
})

const map = ref(null),
  width = ref(0),
  curve = ref(''),
  arrows = ref([])
const columns = computed(() =>
  Math.min(
    visible.value.length || 1,
    Math.max(1, Math.min(width.value > 1430 ? 5 : 4, Math.floor((width.value - 66) / 247)))
  )
)
function position(i) {
  const n = columns.value,
    row = Math.floor(i / n)
  return { gridRow: row + 1, gridColumn: row % 2 ? n - (i % n) : 1 + (i % n) }
}
let observer
function draw() {
  const board = map.value
  if (!board) return
  const rect = board.getBoundingClientRect()
  const points = [...board.querySelectorAll('.pin')].map((el) => {
    const r = el.getBoundingClientRect()
    return { x: r.left - rect.left + r.width / 2, y: r.top - rect.top + r.height / 2 }
  })
  const turns = []
  let line = ''
  points.forEach(({ x, y }, i) => {
    if (!i) {
      line = 'M ' + x + ' ' + y
      return
    }
    const prev = points[i - 1]
    if (columns.value === 1) line += ' V ' + y
    else if (Math.abs(prev.y - y) < 1) {
      line += ' H ' + x
      turns.push({ x: (x + prev.x) / 2, y, rtl: x < prev.x })
    } else {
      const side = x > rect.width / 2 ? 1 : -1
      const edge = side > 0 ? rect.width - 10 : 10,
        r = Math.min(46, (y - prev.y) / 2)
      line +=
        ' H ' +
        (edge - side * r) +
        ' Q ' +
        edge +
        ' ' +
        prev.y +
        ' ' +
        edge +
        ' ' +
        (prev.y + r) +
        ' V ' +
        (y - r) +
        ' Q ' +
        edge +
        ' ' +
        y +
        ' ' +
        (edge - side * r) +
        ' ' +
        y +
        ' H ' +
        x
    }
  })
  curve.value = line
  arrows.value = turns
}
onMounted(() => {
  observer = new ResizeObserver(() => {
    width.value = map.value?.clientWidth || 0
    nextTick(draw)
  })
  observer.observe(map.value)
})
watch([columns, visible], () => nextTick(draw))
onBeforeUnmount(() => observer?.disconnect())
async function saved(id) {
  const key = (story.value.sprint ? 's' : 'e') + id
  await refresh()
  await go(key)
}
function manage(action) {
  const n = story.value
  if (action === 'remove') return remove(n)
  story.value = null
  if (action === 'close') closing.value = n
  else editSprint(n)
}
</script>
<template>
  <Page title="迭代看板" caption="项目大事记 · 沿虚线查看每个阶段的计划、事件和成果">
    <template #actions>
      <el-button v-if="me.can.curateMilestones && hidden.length" text @click="withdrawn = true"
        >已撤下 ({{ hidden.length }})</el-button
      >
      <el-button
        v-if="managesEvents(me)"
        icon="Plus"
        @click="story = { kind: 'MEETING', plan_day: data.today, photos: [] }"
        :disabled="!loaded"
        >添加事件</el-button
      >
      <el-button v-if="me.can.manageSprints" type="primary" icon="Plus" @click="editSprint()">新建迭代</el-button>
    </template>
    <main class="journey" v-loading="!loaded">
      <el-alert v-if="failed" type="warning" :closable="false" title="时间线暂时无法更新"
        ><el-button link @click="load">重新加载</el-button></el-alert
      >
      <div v-if="focus" class="overview">
        <button class="now" @click="go(focus.key)">
          <span>{{ focus.state === '进行中' ? '当前迭代' : focus.state === '计划中' ? '下一迭代' : '最近迭代' }}</span
          ><b>{{ focus.name }} ↓</b>
        </button>
        <span>{{ format(focus.start_day) }} — {{ format(focus.date) }}</span>
        <button class="progress" @click="tasks(focus)">
          <el-progress :percentage="focus.percent" :show-text="false" :stroke-width="6" />{{ focus.finished }} /
          {{ focus.total }} 任务已归档 ↗
        </button>
      </div>
      <el-empty v-if="loaded && !failed && !visible.length" description="还没有展示中的节点" />
      <div
        class="map"
        ref="map"
        :class="{ single: columns === 1, dense: visible.length > 12 }"
        :style="{ '--cols': columns }">
        <svg aria-hidden="true" class="route" width="100%" height="100%">
          <path
            :d="curve"
            fill="none"
            stroke="#86bdb9"
            stroke-width="2"
            stroke-dasharray="4 6"
            stroke-linecap="round" />
          <path
            v-for="(arrow, i) in arrows"
            :key="i"
            d="M -4 -5 L 2 0 L -4 5"
            :transform="'translate(' + arrow.x + ' ' + arrow.y + ') scale(' + (arrow.rtl ? -1 : 1) + ' 1)'"
            fill="none"
            stroke="#429b93"
            stroke-width="2"
            stroke-linecap="round" />
        </svg>
        <article
          v-for="(n, i) in visible"
          :key="n.key"
          class="point"
          :id="'point-' + n.key"
          :style="position(i)"
          :class="{ sprint: n.sprint, done: n.actual_day, live: n.state === '进行中' }">
          <div class="pin">
            <el-icon><component :is="icons[n.kind]" /></el-icon>
          </div>
          <div class="text">
            <div class="date">
              <time>{{ format(n.date) }}</time
              ><span>{{ n.sprint ? '迭代终点' : kinds[n.kind] }}</span>
              <button
                v-if="n.sprint ? me.can.curateMilestones : managesEvents(me)"
                class="edit"
                :aria-label="'编辑 ' + n.name"
                @click="story = n">
                编辑
              </button>
            </div>
            <h3>{{ n.name }}</h3>
            <div class="status">
              {{ n.sprint && n.total && n.finished === n.total && !n.actual_day ? '任务已归档 · 待结束' : n.state }}
              <span v-if="diff(n)" :class="{ late: diff(n) > 0 }">
                · {{ diff(n) < 0 ? '提前' : '晚于计划 ' }}{{ Math.abs(diff(n)) }} 天（原定
                {{ format(n.plan_day) }}）</span
              >
              <button v-if="n.sprint" @click="tasks(n)">· {{ n.finished }}/{{ n.total }} 已归档 ↗</button>
            </div>
            <div v-if="n.sprint" class="period">计划 {{ format(n.start_day) }} — {{ format(n.plan_day) }}</div>
            <p v-if="!n.sprint && n.summary" class="summary"><EventBrief :text="n.summary" /></p>
            <details v-else-if="(n.summary || n.goal)?.length > 64" class="summary">
              <summary>{{ (n.summary || n.goal).slice(0, 56) }}…</summary>
              {{ (n.summary || n.goal).slice(56) }}
            </details>
            <p v-else-if="n.summary || n.goal" class="summary">{{ n.summary || n.goal }}</p>
            <p v-if="n.notes && !n.summary" class="summary"><EventBrief :text="n.notes.split('\n')[0]" /></p>
            <details v-if="n.notes && (n.summary || n.notes.includes('\n'))" class="summary">
              <summary>{{ n.notes.includes('下一步安排') ? (n.notes.includes('暴露的问题') ? '查看问题与安排' : '查看下一步安排') : '事件说明' }}</summary>
              <EventBrief :text="n.summary ? n.notes : n.notes.slice(n.notes.indexOf('\n') + 1)" />
            </details>
            <MeetingDocuments v-if="n.archive" :node="n" compact />
            <MilestoneFiles :files="n.files" :root="root" />
            <div v-if="n.photos.length" class="gallery">
              <el-image
                v-for="(id, j) in n.photos"
                :key="id"
                :src="photo(id)"
                :alt="n.name + ' · ' + (j + 1)"
                fit="cover"
                loading="lazy"
                :preview-src-list="n.photos.map(photo)"
                :initial-index="j"
                preview-teleported
                hide-on-click-modal />
            </div>
            <a v-if="n.demo_url" :href="n.demo_url" target="_blank" rel="noopener noreferrer">查看演示 ↗</a>
          </div>
        </article>
      </div>
    </main>
    <el-dialog
      v-if="withdrawn"
      :model-value="true"
      title="已撤下的节点"
      width="min(520px,94vw)"
      append-to-body
      @close="withdrawn = false">
      <div v-for="n in hidden" :key="n.key" class="restore">
        <span>{{ format(n.date) }}　{{ n.name }}</span
        ><el-button link type="primary" @click="restore(n)">编辑并恢复</el-button>
      </div>
    </el-dialog>
    <SprintEdit
      v-if="active"
      :project="active.project"
      :sprint-id="active.id"
      @sprint-form-closed="active = null"
      @sprint-saved="refresh"
      @sprint-deleted="refresh" />
    <SprintClose :sprint="closing" @close="closing = null" @done="refresh" />
    <MilestoneEditor
      v-if="story"
      :node="story"
      :root="root"
      :today="data.today"
      :sprints="sprints"
      :manager="me.can.manageSprints"
      @manage="manage"
      @close="story = null"
      @saved="saved" />
  </Page>
</template>
<style scoped>
.journey {
  max-width: 1550px;
  margin: auto;
  color: #233a4c;
  min-height: 240px;
}
.journey button {
  font: inherit;
  background: none;
  padding: 0;
  color: inherit;
  border: none;
  cursor: pointer;
}
.overview,
.now,
.progress,
.date,
.gallery,
.restore {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 10px;
}
.overview {
  background: linear-gradient(110deg, #e3f7f1, #f0f8fc);
  padding: 17px 24px;
  border-radius: 14px;
  justify-content: flex-start;
  gap: 12px 20px;
  font-size: 13px;
  color: #527976;
}
.now span {
  color: #047d70;
  font-weight: 600;
}
.now b {
  color: #113d40;
  font-size: 17px;
}
.journey .progress {
  margin-left: auto;
  color: #08756b;
  white-space: nowrap;
}
.progress .el-progress {
  width: 100px;
}
.map {
  display: grid;
  position: relative;
  grid-template-columns: repeat(var(--cols), minmax(0, 1fr));
  padding: 38px 36px;
  gap: 42px 10px;
  margin-top: 12px;
  isolation: isolate;
  border-radius: 16px;
  background: radial-gradient(#b8dbd83b 0.8px, transparent 1px) 0 0/18px 18px;
}
.map.dense {
  row-gap: 30px;
}
.route {
  position: absolute;
  inset: 0;
  z-index: -1;
  pointer-events: none;
}
.point {
  min-width: 0;
  scroll-margin: 50px;
  text-align: center;
  --tone: #536fa4;
  --wash: #ebf1fd;
}
.sprint {
  --tone: #117d7c;
  --wash: #dff6f2;
}
.done {
  --tone: #188865;
  --wash: #e0f5e9;
}
.pin {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  margin: 0 auto 12px;
  background: var(--wash);
  color: var(--tone);
  font-size: 19px;
  border-radius: 50%;
  box-shadow:
    0 0 0 5px white,
    inset 0 0 0 1px #23555512;
}
.sprint .pin {
  background: #07857b;
  color: white;
}
.live .pin {
  box-shadow:
    0 0 0 5px #c4f0e9,
    0 0 0 10px #e8faf6;
}
.text {
  max-width: 350px;
  margin: auto;
  padding: 0 7px;
  overflow-wrap: anywhere;
  line-height: 1.55;
}
.date {
  font-size: 12px;
  gap: 8px;
  color: #66778a;
}
time {
  font-weight: 650;
  font-variant-numeric: tabular-nums;
  color: #3c566a;
  font-size: 14px;
}
.date span {
  color: var(--tone);
  background: var(--wash);
  border-radius: 5px;
  padding: 1px 6px;
}
.journey .edit {
  color: #5a7183;
  text-decoration: underline;
  text-underline-offset: 3px;
  text-decoration-color: #b3c7cb;
}
.journey button:hover,
.journey a:hover {
  color: #00887c;
  text-decoration: underline;
}
h3 {
  font-size: 16px;
  line-height: 1.45;
  margin: 7px 0 3px;
  font-weight: 650;
}
.sprint h3 {
  color: #036a61;
}
.status,
.period {
  font-size: 12px;
  color: #607589;
}
.period {
  margin-top: 2px;
}
.status span,
.live .status,
.done .status {
  color: #138367;
}
.status .late {
  color: #b65d14;
}
.text .summary {
  text-align: left;
  margin: 6px 0 0;
  color: #4b5d6f;
  font-size: 13px;
  white-space: pre-line;
  line-height: 1.65;
}
summary {
  cursor: pointer;
}
.gallery {
  margin: 10px auto 2px;
  gap: 5px;
  max-width: 258px;
}
.gallery .el-image {
  width: 30%;
  aspect-ratio: 1.52;
  border: 1px solid #d9e5ec;
  border-radius: 6px;
  background: #f2f6fa;
}
.gallery .el-image:only-child {
  width: 108px;
}
.text a {
  display: inline-block;
  font-size: 13px;
  color: #00877a;
  text-decoration: none;
  margin-top: 7px;
}
.restore {
  justify-content: space-between;
  padding: 12px;
  border-bottom: 1px solid #edf0f4;
}
.map.single {
  padding: 20px 0;
  row-gap: 26px;
}
.single .point {
  display: flex;
  align-items: flex-start;
  text-align: left;
}
.single .pin {
  flex: none;
  margin: 0 10px 0 1px;
  width: 34px;
  height: 34px;
}
.single .text {
  margin: 0;
  max-width: none;
  min-width: 0;
}
.single .date,
.single .gallery {
  justify-content: flex-start;
  margin-left: 0;
}
@media (max-width: 760px) {
  .journey .progress {
    margin: 0;
  }
  .overview {
    padding: 16px;
  }
  .now {
    justify-content: flex-start;
  }
}
</style>
