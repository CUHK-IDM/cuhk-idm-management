<script setup>
import { ref, computed, watch, nextTick, onBeforeUnmount, shallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElTour, ElTourStep, ElMessage } from 'element-plus'
import { api, useLive, useMe } from './core'
import { helpTopics } from './help'
import GuideFigure from './GuideFigure.vue'
const route = useRoute(),
  router = useRouter(),
  me = useMe()
const root = '/projects/' + route.params.projectId
const open = ref(false),
  scope = ref(null),
  addCases = ref(false),
  failed = ref(false),
  query = ref(''),
  chosen = ref('terms'),
  body = ref(null),
  history = ref([]),
  tour = ref(false),
  step = ref(0),
  targets = shallowRef([])
const topics = computed(() => (scope.value ? helpTopics(scope.value, addCases.value, location.origin + '/api/developer/v1', route.params.projectId) : []))
const groups = ['从零开始', '流程详解', '模块操作', '开发者']
const keyword = computed(() => query.value.trim().toLowerCase())
const matches = computed(() =>
  topics.value.filter((t) =>
    [
      t.title,
      t.lead,
      ...(t.purpose || []),
      ...t.steps.flatMap((s) => s.slice(0, 3)),
      ...t.flow.flat(),
      ...t.backs.flat(),
      ...(t.map || []).flatMap(([title, , desc]) => [title, desc]),
      t.tip
    ]
      .join(' ')
      .toLowerCase()
      .includes(keyword.value)
  )
)
const current = computed(() => matches.value.find((t) => t.id === chosen.value) || matches.value[0])
const byId = (id) => topics.value.find((t) => t.id === id)
const next = computed(() => topics.value[topics.value.indexOf(current.value) + 1])
const local = computed(() =>
  byId(['details', 'teams', 'tags'].includes(route.path.split('/')[3]) ? 'settings' : route.path.split('/')[3])
)
const number = (i) => String(i).padStart(2, '0')
let version = 0,
  run = 0
async function load(clear = true) {
  if (!open.value) return
  const token = ++version
  if (clear) scope.value = null
  failed.value = false
  try {
    const info = await api.get(root + '/help-scope')
    const cases = info.can.formal && info.menus.includes('cases') ? await api.get(root + '/case-targets') : []
    if (token === version) {
      scope.value = info
      addCases.value = cases.length > 0
    }
  } catch {
    if (token === version) {
      scope.value = null
      failed.value = true
    }
  }
}
useLive(() => load(false))
watch(open, (v) => {
  if (v) {
    run++
    load()
  } else version++
})
watch(me, (who, old) => {
  if (!old.userId) return
  if (
    who.userId !== old.userId ||
    JSON.stringify(who.can) !== JSON.stringify(old.can) ||
    String(who.roles) !== String(old.roles)
  ) {
    run++
    tour.value = false
    scope.value = null
    load()
  }
})
watch(
  () => current.value?.id,
  () => body.value?.scrollTo(0, 0)
)
onBeforeUnmount(() => {
  version++
  run++
})
function start() {
  query.value = ''
  chosen.value = 'terms'
  history.value = []
  open.value = true
}
function jump(id, back = false) {
  if (!byId(id)) return
  if (!back && current.value && current.value.id !== id) history.value.push(current.value.id)
  query.value = ''
  chosen.value = id
}
function previous() {
  while (history.value.length) {
    const id = history.value.pop()
    if (byId(id)) {
      jump(id, true)
      return
    }
  }
  jump('terms', true)
}
async function visit(guide = false) {
  const topic = current.value
  if (!topic?.path) return
  const path = root + '/' + topic.path
  open.value = false
  const token = ++run
  await router.push(path)
  if (!guide || token !== run || route.path !== path) return
  // 等待抽屉离场和异步页面数据。空列表、窄屏和只读状态可能没有全部区域。
  await nextTick()
  for (let i = 0; i < 16; i++) {
    await new Promise((resolve) => setTimeout(resolve, i ? 100 : 380))
    if (token !== run || route.path !== path) return
    const page = document.querySelector('.project-layout-container .main-content')
    const items = topic.map
      .map(([title, selector, description]) => ({
        title,
        description,
        el: selector
          .split(',')
          .map((part) => page?.querySelector(part.trim()))
          .find((el) => el?.getClientRects().length)
      }))
      .filter((t) => t.el)
    if (items.length === topic.map.length || i === 15) {
      if (!items.length) return ElMessage.info('当前页面暂无可定位的区域，可打开帮助查看图文步骤')
      targets.value = items
      step.value = 0
      tour.value = true
      return
    }
  }
}
watch(
  () => route.fullPath,
  () => {
    tour.value = false
  }
)
</script>
<template>
  <el-button class="manual-trigger" text icon="QuestionFilled" title="帮助手册" aria-label="帮助手册" @click="start"
    ><span class="hidden-xs-only">帮助</span></el-button
  >
  <el-tour
    class="manual-tour"
    v-if="tour"
    v-model="tour"
    v-model:current="step"
    :target-area-clickable="false"
    :scroll-into-view-options="{ block: 'center', inline: 'nearest' }">
    <el-tour-step v-for="t in targets" :key="t.title" :target="t.el" :title="t.title" :description="t.description" />
  </el-tour>
  <el-drawer
    v-model="open"
    append-to-body
    title="帮助手册"
    size="min(1060px,100vw)"
    destroy-on-close
    class="project-manual">
    <div class="book" v-loading="!failed && !scope">
      <el-result v-if="failed" title="暂时无法读取帮助内容"
        ><template #extra><el-button @click="load()">重新加载</el-button></template></el-result
      >
      <template v-if="scope">
        <div class="search">
          <el-input
            v-model="query"
            clearable
            prefix-icon="Search"
            placeholder="搜索操作或问题，例如「确认完成」「受阻」"
            aria-label="搜索帮助手册" />
          <el-button v-if="local" text type="primary" @click="jump(local.id)">本页指南 · {{ local.title }}</el-button>
          <el-button v-if="byId('developer')" text type="primary" @click="jump('developer')">开发者手册</el-button>
          <span class="role">{{ scope.roleNames.filter(r=>scope.menus.includes('cases') || r!=='测试').join(' · ') || (scope.admin ? '管理员' : '成员') }}</span>
        </div>
        <div v-if="current" class="chapters">
          <nav aria-label="手册目录">
            <template v-for="group in groups" :key="group">
              <h4 v-if="matches.some((t) => t.kind === group)">{{ group }}</h4>
              <button
                v-for="t in matches.filter((t) => t.kind === group)"
                :key="t.id"
                :aria-current="current.id === t.id"
                @click="jump(t.id)">
                {{ t.title }}
              </button>
            </template>
          </nav>
          <article ref="body">
            <div class="bar">
              <button v-if="history.length" @click="previous">← 返回上一节</button
              ><span v-else>{{ current.kind }}　/　{{ number(topics.indexOf(current) + 1) }}</span>
              <div v-if="current.path">
                <el-button @click="visit()">打开{{ current.title }}</el-button>
                <el-button type="primary" @click="visit(true)">在页面上学</el-button>
              </div>
            </div>
            <h2>{{ current.title }}</h2>
            <p class="lead">{{ current.lead }}</p>
            <section v-if="current.purpose" class="purpose">
              <h3>模块用途</h3>
              <p v-for="line in current.purpose" :key="line">{{ line }}</p>
            </section>
            <GuideFigure :topic="current" @jump="jump" />
            <h3>
              {{
                current.path
                  ? '操作步骤'
                  : current.id === 'terms'
                    ? '概念说明'
                    : current.id === 'start'
                      ? '从创建到交付'
                      : '流程说明'
              }}
            </h3>
            <ol>
              <li
                v-for="([name, content, example, id], i) in current.steps"
                :key="name"
                :class="{ found: keyword && [name, content, example].join(' ').toLowerCase().includes(keyword) }">
                <span>{{ number(i + 1) }}</span>
                <div>
                  <b>{{ name }}</b>
                  <p v-for="(line, j) in content.split('\n')" :key="j">{{ line }}</p>
                  <div v-if="example" class="example" style="overflow-wrap:anywhere">{{ example }}</div>
                  <button v-if="byId(id)" @click="jump(id)">
                    查看「{{ byId(id).title }}」{{ byId(id).path ? '操作步骤' : '流程' }} →
                  </button>
                </div>
              </li>
            </ol>
            <aside v-if="current.tip">{{ current.tip }}</aside>
            <footer>
              <button v-if="next" @click="jump(next.id)">下一节　{{ next.title }} →</button>
              <button v-for="id in current.links.filter((k) => k !== next?.id)" :key="id" @click="jump(id)">
                {{ byId(id).title }}
              </button>
            </footer>
          </article>
        </div>
        <el-empty v-else description="没有匹配的条目，请换个关键词" />
      </template>
    </div>
  </el-drawer>
</template>
<style scoped>
:global(.manual-tour .el-tour__content) {
  max-width: calc(100vw - 24px);
}
.manual-trigger {
  margin: 0 4px;
  padding: 8px;
  color: #354658;
}
:global(.project-manual .el-drawer__header) {
  margin: 0;
  padding: 21px 24px 0;
  color: #20374a;
  font-weight: 700;
}
.book {
  height: 100%;
  display: flex;
  flex-direction: column;
  gap: 16px;
  color: #23394c;
  font-size: 14px;
}
.search,
.bar,
footer {
  display: flex;
  align-items: center;
  gap: 12px;
}
.search .el-input {
  flex: 1;
}
.role,
.bar {
  color: #668193;
  font-size: 13px;
}
.chapters {
  display: grid;
  grid-template-columns: 216px minmax(0, 1fr);
  min-height: 0;
  flex: 1;
  border-top: 1px solid #e7edf1;
}
nav,
article {
  overflow: auto;
  overscroll-behavior: contain;
}
nav {
  padding: 0 12px 16px 0;
  border-right: 1px solid #e7edf1;
}
h4 {
  font-size: 12px;
  margin: 21px 10px 7px;
  color: #758b9e;
  letter-spacing: 1px;
}
nav button,
.bar > button,
li button,
footer button {
  font: inherit;
  color: #027b70;
  border: 0;
  cursor: pointer;
  text-align: left;
  padding: 0;
  background: transparent;
}
nav button {
  width: 100%;
  display: block;
  padding: 10px;
  border-radius: 8px;
  color: #425569;
}
nav button:hover {
  background: #f5f8fa;
}
nav button[aria-current='true'] {
  color: #00796d;
  background: #def5ef;
  font-weight: 600;
}
article {
  padding: 0 22px 36px 30px;
}
.bar {
  justify-content: space-between;
  position: sticky;
  top: 0;
  background: white;
  min-height: 52px;
  z-index: 3;
  flex-wrap: wrap;
  padding: 6px 0;
}
h2 {
  font-size: 26px;
  margin: 8px 0;
  letter-spacing: 0.2px;
}
p {
  color: #40576b;
  line-height: 1.85;
  margin: 6px 0;
  font-size: 15px;
}
.purpose {
  margin: 16px 0;
  padding: 12px 18px;
  border-left: 3px solid var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-radius: 4px;
  h3 {
    margin: 0 0 5px;
    font-size: 15px;
  }
  p {
    margin: 4px 0;
    line-height: 1.75;
  }
}
.lead {
  color: #546d80;
}
h3 {
  font-size: 18px;
  margin: 25px 0 17px;
}
ol {
  list-style: none;
  padding: 0;
  margin: 0;
}
li {
  display: grid;
  grid-template-columns: 34px 1fr;
  gap: 14px;
  padding: 0 4px 24px;
  position: relative;
}
li > span {
  color: #047666;
  background: #e3f5ef;
  font-weight: 650;
  text-align: center;
  line-height: 31px;
  height: 31px;
  border-radius: 9px;
  z-index: 1;
}
li:not(:last-child):before {
  content: '';
  position: absolute;
  left: 20px;
  top: 32px;
  bottom: 0;
  border-left: 1px dashed #cfe2e1;
}
li b {
  line-height: 31px;
  font-size: 17px;
}
li.found b {
  background: #fff3bf;
}
.book li .example,
aside {
  font-size: 14px;
  color: #556f82;
  background: #f4f8fb;
  line-height: 1.75;
  padding: 10px 13px;
  border-radius: 7px;
}
li button {
  margin-top: 10px;
  font-size: 13px;
}
li button:hover,
footer button:hover {
  text-decoration: underline;
}
aside {
  background: #eaf8f4;
  color: #186559;
}
footer {
  border-top: 1px solid #e5edf0;
  margin-top: 24px;
  padding-top: 19px;
  flex-wrap: wrap;
}
footer button {
  background: #edf7f5;
  padding: 9px 12px;
  border-radius: 7px;
}
@media (max-width: 740px) {
  .role,
  h4 {
    display: none;
  }
  .chapters {
    display: flex;
    flex-direction: column;
  }
  nav {
    display: flex;
    flex: none;
    white-space: nowrap;
    border: none;
    padding: 8px 0;
  }
  nav button {
    width: auto;
  }
  article {
    padding: 0 4px 25px;
  }
  .bar {
    min-height: 30px;
    gap: 5px;
  }
  .bar .el-button {
    padding: 7px;
  }
  .search {
    gap: 3px;
  }
  .search .el-button {
    padding: 4px;
  }
  h2 {
    font-size: 21px;
  }
  li {
    gap: 8px;
  }
}
</style>
