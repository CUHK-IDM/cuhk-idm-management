<script setup>
// 任务时间轴按本地日期分组，默认从最新的动态开始。
import { ref, reactive, watch, computed } from 'vue'
import dayjs from 'dayjs'
import store from '@/modules/store'
import OutputEditor from './OutputEditor.vue'
import OutputLinks from './OutputLinks.vue'
import {selectedOutputs} from './outputs'
import Attach from './Attach.vue'
import { api, full, changed } from './core'
import { groupTimeline } from './taskTimeline'
const props = defineProps({ task: { type: Object, required: true } })
const emit = defineEmits(['refresh'])
const items = ref([])
const loading = ref(false)
const failed = ref(false)
const expanded = ref(false)
const filter = ref('all')
const oldest = ref(false)
const days = computed(() => groupTimeline(items.value, filter.value, oldest.value))
const count = computed(() => days.value.reduce((n, day) => n + day.events.length, 0))
const filters = [
  { label: '全部', value: 'all' },
  { label: '进展', value: 'progress' },
  { label: '关键节点', value: 'key' },
  { label: '流程记录', value: 'flow' }
]
const form = reactive({ kind: 'PROGRESS', content: '', milestoneId: '', files: [], outputs: [] })
const sending = ref(false)
const canProgress = computed(() => props.task.actions?.progress !== undefined)
const canComment = computed(() => props.task.actions?.comment !== undefined)
const openNodes = computed(() => (props.task.milestones || []).filter((m) => !m.done_at))
let request = 0
async function load() {
  const token = ++request
  loading.value = true
  failed.value = false
  try {
    const result = await api.get('/tasks/' + props.task.id + '/timeline')
    if (token === request) items.value = result
  } catch {
    if (token === request) failed.value = true
  } finally {
    if (token === request) loading.value = false
  }
}
watch(() => [props.task.id, props.task.revision], load, { immediate: true })
watch(canProgress, (v) => !v && (form.kind = 'COMMENT'), { immediate: true })
async function submit() {
  sending.value = true
  try {
    await api.post('/tasks/' + props.task.id + '/progress', {
      kind: form.kind,
      content: form.content,
      milestoneId: form.kind === 'PROGRESS' ? form.milestoneId || null : null,
      outputs: form.kind === 'PROGRESS' ? selectedOutputs(form.outputs) : [],
      fileIds: form.files.map((f) => f.id)
    })
    Object.assign(form, { content: '', milestoneId: '', files: [], outputs: [] })
    expanded.value = false
    filter.value = 'all'
    oldest.value = false
    changed()
    emit('refresh')
  } catch {
    /* 已提示 */
  } finally {
    sending.value = false
  }
}
async function withdraw(x) {
  await api.post('/progress/' + x.id + '/withdraw')
  changed()
  emit('refresh')
}
const myId = String(store.get('user')?.id || '')
const canWithdraw = (x) => ['PROGRESS', 'COMMENT'].includes(x.kind) && x.id && !x.withdrawn && dayjs().diff(dayjs(x.at), 'minute') < 10 && x.actor_id === myId && !props.task.outputs?.some(o=>o.progress_id===x.id && o.round_no)
const STAGE = { TODO: '未开始', DEV: '执行中', TEST: '测试', DONE: '完成', DESIGNING: '待设计', REVIEWING: '待评审' }
const FIELD = { due_time: '截止时间', owner: '负责人', tester: '测试人', sprint: '所属迭代' }
const icon = { GITHUB: 'Connection', PROGRESS: 'EditPen', COMMENT: 'ChatDotRound', FLOW: 'Switch', CHANGE: 'Edit', TEST: 'Finished', BLOCK: 'Warning', UNBLOCK: 'CircleCheck' }
const labels = { GITHUB: '关联 GitHub 提交', PROGRESS: '提交进展', COMMENT: '评论', FLOW: '状态流转', CHANGE: '信息变更', TEST: '测试结论', BLOCK: '登记阻塞', UNBLOCK: '解除阻塞' }
function eventLabel(x) {
  if (x.withdrawn) return '已撤回' + (x.kind === 'COMMENT' ? '评论' : '进展')
  if (x.kind === 'COMMENT' && x.legacy) return '评论（旧版）'
  if (x.kind === 'PROGRESS') return x.milestone_name ? '关键节点' : '普通进展'
  if (x.kind === 'FLOW') {
    if (!x.from || x.from === x.to) return x.note || STAGE[x.to] || labels.FLOW
    return (STAGE[x.from] || x.from) + ' → ' + (STAGE[x.to] || x.to)
  }
  if (x.kind === 'CHANGE') return '修改' + (FIELD[x.field] || x.field)
  if (x.kind === 'TEST') return '第 ' + x.round_no + ' 轮测试' + (x.conclusion === 'PASS' ? '通过' : '不通过')
  return labels[x.kind] || x.kind
}
const valueText = (x, v) => (x.field === 'due_time' && v ? full(v) : v || '（空）')
</script>
<template>
  <div class="v3-timeline">
    <div v-if="canProgress || canComment" class="composer">
      <el-segmented
        v-if="canProgress"
        v-model="form.kind"
        @change="expanded = true"
        :options="[
          { label: '提交进展', value: 'PROGRESS' },
          { label: '只写评论', value: 'COMMENT' }
        ]"
        size="small" />
      <el-form label-position="top" @submit.prevent>
        <el-form-item class="draft">
          <el-input
            v-model="form.content"
            type="textarea"
            :aria-label="form.kind === 'PROGRESS' ? '进展内容' : '评论内容'"
            :rows="expanded ? 3 : 1"
            @focus="expanded = true"
            maxlength="5000"
            :placeholder="form.kind === 'PROGRESS' ? '今天完成了什么、遇到什么问题、下一步做什么' : '评论不计入进展，不影响「多久没进展」的统计'" />
        </el-form-item>
        <div v-show="expanded" class="editor-tools">
          <el-form-item v-if="form.kind === 'PROGRESS'" label="工作成果">
            <OutputEditor v-model="form.outputs"/>
          </el-form-item>
          <div class="row">
            <el-form-item v-if="form.kind === 'PROGRESS' && openNodes.length" label="完成节点">
              <el-select v-model="form.milestoneId" clearable placeholder="普通进展（选中节点即完成）" style="width: 260px">
                <el-option v-for="m in openNodes" :key="m.id" :label="m.name + '（计划 ' + m.planned_date + '）'" :value="m.id" />
              </el-select>
            </el-form-item>
            <el-form-item label="附件">
              <Attach v-model="form.files" hint="截图、文档、日志等" />
            </el-form-item>
          </div>
          <el-button type="primary" :loading="sending" :disabled="!form.content.trim()" @click="submit">{{ form.kind === 'PROGRESS' ? '提交进展' : '发表评论' }}</el-button>
          <el-button text @click="expanded = false">收起</el-button>
          <span v-if="form.kind === 'PROGRESS'" class="muted">提交后 10 分钟内可撤回</span>
        </div>
      </el-form>
    </div>
    <div class="trail-tools">
      <el-segmented v-model="filter" :options="filters" aria-label="筛选任务动态" />
      <span class="summary">{{ days.length }} 天 · {{ count }} 条</span>
      <el-button text size="small" icon="Sort" @click="oldest = !oldest">{{ oldest ? '最早在前' : '最新在前' }}</el-button>
    </div>
    <div v-if="failed" class="retry">
      {{ items.length ? '更新失败，当前显示上次的记录' : '时间轴加载失败' }}
      <el-button link type="primary" @click="load">重新加载</el-button>
    </div>
    <el-skeleton v-if="loading && !items.length" :rows="4" animated />
    <el-empty v-else-if="!failed && !count" :description="filter === 'key' ? '尚未达成关键节点。提交进展时选择已完成的计划节点即可记录。' : items.length ? '没有符合筛选条件的记录' : '还没有记录'" :image-size="60">
      <el-button v-if="items.length" link type="primary" @click="filter = 'all'">查看全部</el-button>
    </el-empty>
    <div v-else class="trail">
      <section v-for="day in days" :key="day.date" class="day-group">
        <h4>
          <span v-if="day.relative" class="relative">{{ day.relative }}</span>
          {{ day.label }}
          <small>{{ day.weekday }}</small>
          <small class="day-count">{{ day.events.length }} 条</small>
        </h4>
        <ol>
          <li v-for="{x, key, time} in day.events" :key="key" :class="[x.kind, { negative: x.conclusion === 'FAIL', withdrawn: x.withdrawn }]">
            <time :title="full(x.at)">{{ time }}</time>
            <span class="pin"><el-icon><component :is="icon[x.kind] || 'Clock'" /></el-icon></span>
            <article class="item">
              <div class="who">
                <b>{{ x.actor_name || '系统' }}</b>
                <span class="event-label">{{ eventLabel(x) }}</span>
                <el-button v-if="canWithdraw(x)" link size="small" type="danger" @click="withdraw(x)">撤回</el-button>
              </div>
              <template v-if="!x.withdrawn">
                <div v-if="x.milestone_name" class="milestone"><el-icon><Flag /></el-icon>完成节点 · {{ x.milestone_name }}</div>
                <div v-if="x.content" class="text">{{ x.content }}</div>
                <div v-if="x.kind === 'FLOW' && x.note && x.from && x.from !== x.to" class="text">{{ x.note }}</div>
                <div v-if="x.kind === 'CHANGE'" class="text">
                  {{ valueText(x, x.old_value) }} → {{ valueText(x, x.new_value) }}
                  <div v-if="x.reason">变更原因 · {{ x.reason }}</div>
                </div>
                <OutputLinks v-if="['GITHUB','PROGRESS'].includes(x.kind)" :rows="task.outputs?.filter(o => o.progress_id === x.id)" />
                <div v-if="x.files?.length" class="files">
                  <a v-for="f in x.files" :key="f.id" :href="f.url" target="_blank" rel="noopener"><el-icon><Paperclip /></el-icon>{{ f.name }}</a>
                </div>
              </template>
            </article>
          </li>
        </ol>
      </section>
    </div>
  </div>
</template>
<style scoped>
.v3-timeline { container-type: inline-size; min-width: 0; }
.composer { background: var(--el-fill-color-lighter); border-radius: 8px; padding: 10px 12px; margin-bottom: 14px; }
.composer .el-segmented { margin-bottom: 8px; }
.draft { margin-bottom: 0; }
.editor-tools { padding-top: 12px; }
.row, .trail-tools, .who, .files, .day-group h4, .retry, .milestone { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.row { gap: 18px; }
.trail-tools { margin-bottom: 16px; }
.trail-tools .el-button { padding-inline: 5px; }
.trail-tools .el-segmented { --el-segmented-item-selected-bg-color: var(--el-color-primary); --el-segmented-item-selected-color: white; }
.muted, .summary, .day-group small, time { color: var(--el-text-color-regular); font-size: 12px; font-weight: 400; }
.summary { margin-left: auto; }
.retry { color: var(--el-color-warning-dark-2); font-size: 13px; margin: 10px 0; }
.trail { --clock: 45px; --axis: 30px; --canvas: var(--el-bg-color); position: relative; }
.trail::before { content: ''; position: absolute; left: calc(var(--clock) + var(--axis) / 2 - 1px); top: 12px; bottom: 15px; width: 2px; background: var(--el-border-color); }
.day-group h4 { position: relative; padding: 6px 10px; background: var(--el-fill-color-light); border-radius: 6px; color: var(--el-text-color-primary); font-size: 14px; line-height: 20px; margin: 0; }
.day-count { margin-left: auto; }
.relative { color: var(--el-color-primary); font-size: 13px; }
ol { margin: 0; padding: 12px 0 16px; list-style: none; }
li { position: relative; display: grid; grid-template-columns: var(--clock) var(--axis) minmax(0,1fr); align-items: start; --accent: #576b86; --tint: #eef2f7; }
li + li { margin-top: 10px; }
.day-group:last-child li:last-child::before { content: ''; position: absolute; top: 20px; bottom: -2px; left: var(--clock); width: var(--axis); background: var(--canvas); }
.PROGRESS, .GITHUB { --accent: #007c70; --tint: #e6f6f1; }
.FLOW { --accent: #365eab; --tint: #ebf1fd; }
.CHANGE { --accent: #8157b2; --tint: #f1ecfa; }
.TEST, .UNBLOCK { --accent: #257439; --tint: #eaf6ea; }
.BLOCK, .negative { --accent: #b34128; --tint: #fff0eb; }
.withdrawn { --accent: #697580; --tint: #eef1f4; }
time { font-variant-numeric: tabular-nums; line-height: 40px; }
.pin { position: relative; display: grid; place-items: center; justify-self: center; margin-top: 7px; width: 26px; height: 26px; border-radius: 50%; box-shadow: 0 0 0 3px var(--canvas); }
.pin, .event-label { color: var(--accent); background: var(--tint); }
.item { margin-left: 10px; padding: 9px 12px; border-radius: 8px; border: 1px solid var(--el-border-color-lighter); overflow-wrap: anywhere; min-width: 0; }
.PROGRESS:not(.withdrawn) .item { border-color: var(--el-color-primary-light-7); }
.who { font-size: 13px; line-height: 20px; }
.who .el-button { margin-left: auto; }
.event-label { border-radius: 4px; font-size: 12px; padding: 0 6px; }
.milestone { margin-top: 6px; color: var(--el-color-primary); font-size: 13px; font-weight: 600; }
.text { white-space: pre-wrap; margin-top: 5px; line-height: 1.65; font-size: 13px; }
.PROGRESS .text { font-size: 14px; }
.files { margin-top: 6px; font-size: 12px; }
.files a { color: var(--el-color-primary); display: inline-flex; align-items: center; gap: 3px; }
@container (max-width: 445px) {
  .trail { --clock: 0px; --axis: 26px; }
  .summary { display: none; }
  .trail-tools { justify-content: space-between; }
  .item { grid-column: 3; grid-row: 1; margin-left: 6px; padding: 8px; }
  .who { padding-right: 40px; }
  .pin { grid-column: 2; grid-row: 1; }
  time { position: absolute; right: 8px; top: 9px; line-height: 20px; }
}
</style>
