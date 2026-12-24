<script setup>
// 任务时间轴（6.4）：提交进展 / 评论，按时间倒序显示进展、评论、流转、测试结论、信息变更、阻塞。
import { ref, reactive, watch, computed } from 'vue'
import dayjs from 'dayjs'
import store from '@/modules/store'
import OutputEditor from './OutputEditor.vue'
import OutputLinks from './OutputLinks.vue'
import {selectedOutputs} from './outputs'
import Attach from './Attach.vue'
import { api, ago, full, changed } from './core'
const props = defineProps({ task: { type: Object, required: true } })
const emit = defineEmits(['refresh'])
const items = ref([])
const loading = ref(false)
const form = reactive({ kind: 'PROGRESS', content: '', milestoneId: '', files: [], outputs: [] })
const sending = ref(false)
const canProgress = computed(() => props.task.actions?.progress !== undefined)
const canComment = computed(() => props.task.actions?.comment !== undefined)
const openNodes = computed(() => (props.task.milestones || []).filter((m) => !m.done_at))
async function load() {
  loading.value = true
  try {
    items.value = await api.get('/tasks/' + props.task.id + '/timeline')
  } finally {
    loading.value = false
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
const color = { GITHUB: '#11979b', PROGRESS: '#3a7bd5', COMMENT: '#909399', FLOW: '#8e6bd8', CHANGE: '#f08c00', TEST: '#11979b', BLOCK: '#e5484d', UNBLOCK: '#3a9d5d' }
const valueText = (x, v) => (x.field === 'due_time' && v ? full(v) : v || '（空）')
</script>
<template>
  <div class="v3-timeline">
    <div v-if="canProgress || canComment" class="composer">
      <el-segmented
        v-if="canProgress"
        v-model="form.kind"
        :options="[
          { label: '提交进展', value: 'PROGRESS' },
          { label: '只写评论', value: 'COMMENT' }
        ]"
        size="small" />
      <el-form label-position="top" @submit.prevent>
        <el-form-item :label="form.kind === 'PROGRESS' ? '进展内容' : '评论内容'" required>
          <el-input
            v-model="form.content"
            type="textarea"
            :rows="3"
            maxlength="5000"
            :placeholder="form.kind === 'PROGRESS' ? '今天完成了什么、遇到什么问题、下一步做什么' : '评论不计入进展，不影响「多久没进展」的统计'" />
        </el-form-item>
        <el-form-item v-if="form.kind === 'PROGRESS'" label="工作成果">
          <OutputEditor v-model="form.outputs"/>
        </el-form-item>
        <div class="row">
          <el-form-item v-if="form.kind === 'PROGRESS' && openNodes.length" label="完成节点">
            <el-select v-model="form.milestoneId" clearable placeholder="选择后该节点标记为已完成" style="width: 240px">
              <el-option v-for="m in openNodes" :key="m.id" :label="m.name + '（计划 ' + m.planned_date + '）'" :value="m.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="附件">
            <Attach v-model="form.files" hint="截图、文档、日志等" />
          </el-form-item>
        </div>
        <el-button type="primary" :loading="sending" :disabled="!form.content.trim()" @click="submit">{{ form.kind === 'PROGRESS' ? '提交进展' : '发表评论' }}</el-button>
        <span v-if="form.kind === 'PROGRESS'" class="muted"> 进展提交后不能修改，10 分钟内可以撤回</span>
      </el-form>
    </div>
    <el-skeleton v-if="loading && !items.length" :rows="4" animated />
    <el-empty v-else-if="!items.length" description="还没有记录" :image-size="60" />
    <el-timeline v-else>
      <el-timeline-item v-for="(x, i) in items" :key="i" :timestamp="full(x.at) + ' · ' + ago(x.at)" :color="color[x.kind]" placement="top">
        <div class="item" :class="x.kind">
          <div class="who">
            <el-icon><component :is="icon[x.kind]" /></el-icon>
            <b>{{ x.actor_name || '系统' }}</b>
            <template v-if="x.kind === 'GITHUB'">关联 GitHub 提交</template>
            <template v-else-if="x.kind === 'PROGRESS'">提交进展</template>
            <template v-else-if="x.kind === 'COMMENT'">评论{{ x.legacy ? '（旧版）' : '' }}</template>
            <template v-else-if="x.kind === 'FLOW'">{{ x.from && x.from !== x.to ? STAGE[x.from] + ' → ' + STAGE[x.to] : '' }}</template>
            <template v-else-if="x.kind === 'CHANGE'">修改{{ FIELD[x.field] || x.field }}</template>
            <template v-else-if="x.kind === 'TEST'">
              第 {{ x.round_no }} 轮测试
              <el-tag size="small" :type="x.conclusion === 'PASS' ? 'success' : 'danger'">{{ x.conclusion === 'PASS' ? '通过' : '不通过' }}</el-tag>
            </template>
            <template v-else-if="x.kind === 'BLOCK'">登记阻塞</template>
            <template v-else-if="x.kind === 'UNBLOCK'">解除阻塞</template>
            <el-tag v-if="x.milestone_name" size="small" type="success" effect="plain">完成节点：{{ x.milestone_name }}</el-tag>
            <el-button v-if="canWithdraw(x)" link size="small" type="danger" @click="withdraw(x)">撤回</el-button>
          </div>
          <div v-if="x.withdrawn" class="muted">（已撤回）</div>
          <div v-else-if="x.content" class="text">{{ x.content }}</div>
          <div v-if="x.kind === 'FLOW' && x.note" class="text">{{ x.note }}</div>
          <div v-if="x.kind === 'CHANGE'" class="text">
            {{ valueText(x, x.old_value) }} → {{ valueText(x, x.new_value) }}<span v-if="x.reason">；原因：{{ x.reason }}</span>
          </div>
          <OutputLinks v-if="['GITHUB','PROGRESS'].includes(x.kind) && !x.withdrawn" :rows="task.outputs?.filter(o=>o.progress_id===x.id)"/>
          <div v-if="x.files?.length" class="files">
            <a v-for="f in x.files" :key="f.id" :href="f.url" target="_blank" rel="noopener"><el-icon><Paperclip /></el-icon>{{ f.name }}</a>
          </div>
        </div>
      </el-timeline-item>
    </el-timeline>
  </div>
</template>
<style scoped>
.composer { background: var(--el-fill-color-lighter); border-radius: 8px; padding: 12px 14px; margin-bottom: 18px; }
.composer .el-segmented { margin-bottom: 8px; }
.row { display: flex; gap: 18px; flex-wrap: wrap; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.who { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; font-size: 13px; }
.text { white-space: pre-wrap; margin-top: 4px; line-height: 1.7; font-size: 13px; }
.item.FLOW .text, .item.CHANGE .text { color: var(--el-text-color-regular); }
.files { display: flex; gap: 12px; flex-wrap: wrap; margin-top: 4px; font-size: 12px; }
.files a { color: var(--el-color-primary); display: inline-flex; align-items: center; gap: 3px; }
</style>
