<script setup>
import { computed } from 'vue'
import { isGeneral, taskStatus, codeLabel, PRIORITY, STATUS, flags, plain, full, day } from './core'
const props = defineProps({ task: Object, showStatus: Boolean, finishing: Boolean })
defineEmits(['open', 'finish'])
const t = computed(() => props.task)
const general = computed(() => isGeneral(t.value))
const preview = computed(() => general.value ? t.value.description_preview : plain(t.value.description_preview))
const active = computed(() => ['TODO','DEV'].includes(t.value.status))
const marks = computed(() => flags(t.value))
</script>
<template>
  <article class="card" :class="{done:t.status==='ARCHIVED'}" tabindex="0" draggable="true"
    :aria-label="t.name + '，' + taskStatus(t)" @click="$emit('open')" @keydown.enter.self="$emit('open')">
    <div class="top">
      <span class="code">{{ codeLabel(t.code,'TASK') }}</span>
      <span class="kind" :class="{office:general}">{{ general ? '事务' : '开发' }}</span>
      <span class="priority" :style="{ '--tone': PRIORITY[t.priority]?.color }">
        <i /><i /><i />{{ PRIORITY[t.priority]?.name }}
      </span>
    </div>
    <h4 class="name">{{ t.name }}</h4>
    <div v-if="preview" class="summary" :title="preview">{{ preview }}</div>
    <div v-if="t.requirement_name" class="origin"><el-icon><Tickets /></el-icon><span>{{ t.requirement_name }}</span></div>
    <div v-if="t.progress_preview" class="latest"><b>进展</b> {{ plain(t.progress_preview) }}</div>
    <div v-if="t.node_total" class="nodes">
      <i v-for="n in t.node_total" :key="n" :class="{ filled:n<=t.node_done }" />
      <span>{{ t.node_done }}/{{ t.node_total }}</span>
    </div>
    <div class="tags" v-if="marks.length || (!t.direct_finish && active && !t.case_count) || t.test_round > 1">
      <el-tag v-for="f in marks" :key="f.text" size="small" :type="f.type" effect="light">{{ f.text }}</el-tag>
      <el-tag v-if="!t.direct_finish && active && !t.case_count" size="small" type="warning">无用例</el-tag>
      <span v-if="t.test_round > 1">第 {{ t.test_round }} 轮</span>
    </div>
    <div class="dates" :title="full(t.planned_start || t.created_time) + ' — ' + full(t.due_time)">
      <el-icon><Calendar /></el-icon>{{ day(t.planned_start || t.created_time) }}
      <span class="dash">→</span><span :class="{ late:t.overdue_days }">{{ t.due_time ? day(t.due_time) : '不限期' }}</span>
    </div>
    <div class="meta">
      <span class="who"><i>{{ (t.owner_name || '?').slice(-1) }}</i>{{ t.owner_name || '未指定' }}</span>
      <span v-if="showStatus && t.can_finish" class="state" :style="{color:STATUS[t.status]?.color}">{{ taskStatus(t) }}</span>
      <button v-if="t.can_finish" type="button" class="finish" :disabled="finishing || t.blocked" :title="t.blocked ? '请先解除阻塞' : '完成任务'" @click.stop="$emit('finish')"><el-icon><Check /></el-icon>完成</button>
      <span v-else-if="showStatus || t.status==='ARCHIVED'" class="state" :style="{color:STATUS[t.status]?.color}">{{ taskStatus(t) }}</span>
      <span v-else-if="['WAIT_TEST','TESTING'].includes(t.status) && t.tester_name">测试 · {{ t.tester_name }}</span>
    </div>
  </article>
</template>
<style scoped>
.card { position:relative; display:flex; flex-direction:column; gap:9px; padding:14px; margin-bottom:10px; border-radius:12px; background:var(--el-bg-color); border:1px solid var(--line); box-shadow:0 2px 4px #1d365407; cursor:pointer; transition:box-shadow .18s,border-color .18s; color:var(--el-text-color-primary); overflow-wrap:anywhere }
.card:hover,.card:focus-visible {border-color:var(--el-color-primary-light-5); box-shadow:0 5px 16px #15493914;outline:none}
.top,.meta,.who,.tags,.nodes,.priority,.dates,.origin,.finish {display:flex;align-items:center;gap:6px;font-size:12px;color:var(--muted)}
.code {font-size:11px;letter-spacing:.25px;font-weight:600}
.kind {padding:1px 6px;border-radius:4px;background:var(--el-color-primary-light-9);color:var(--el-color-primary);font-size:11px}
.office {background:light-dark(#eeeafe,#383258);color:light-dark(#6d4cc2,#d0c0ff)}
.priority {margin-left:auto;color:var(--tone);font-weight:600;gap:2px}
.priority i {width:3px;height:5px;background:currentColor;align-self:flex-end;border-radius:1px;margin-bottom:3px}
.priority i:nth-child(2){height:8px}.priority i:nth-child(3){height:11px;margin-right:3px}
h4 {font-size:15px;line-height:1.48;font-weight:650;margin:0}
.summary,.latest {font-size:13px;line-height:1.65;display:-webkit-box;-webkit-box-orient:vertical;-webkit-line-clamp:3;overflow:hidden;color:var(--el-text-color-regular);white-space:pre-line}
.origin span {white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.latest {font-size:12px;padding:6px 9px;background:var(--el-fill-color-lighter);border-radius:7px;-webkit-line-clamp:2;max-height:40px;box-sizing:content-box}
.latest b {color:var(--el-color-primary);font-weight:600;margin-right:4px}
.tags,.meta {flex-wrap:wrap}
.dates {font-variant-numeric:tabular-nums;gap:6px}
.late {color:var(--el-color-danger)}.dash {opacity:.65}
.meta {border-top:1px solid var(--line);padding-top:10px;justify-content:space-between}
.who {font-weight:500;color:var(--el-text-color-regular)}
.who i {width:23px;height:23px;border-radius:50%;background:var(--el-color-primary-light-9);color:var(--el-color-primary);display:grid;place-items:center;font-style:normal}
.finish {color:var(--el-color-primary);background:transparent;border:1px solid var(--el-color-primary-light-5);border-radius:7px;padding:4px 8px;cursor:pointer;font-weight:600}
.finish:hover {background:var(--el-color-primary-light-9)}.finish:disabled {opacity:.5;cursor:not-allowed}
.nodes {gap:3px}.nodes i {height:4px;flex:1;background:var(--el-border-color-lighter);border-radius:4px}.nodes .filled {background:var(--el-color-primary)}
</style>
