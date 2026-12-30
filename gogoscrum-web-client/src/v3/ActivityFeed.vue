<script setup>
import { ago, full, plain } from './core'
defineProps({ items:Array })
defineEmits(['open'])
const ACT = { PROGRESS:'提交了进展', COMMENT:'评论了', FLOW:'更新了', GITHUB:'关联了提交' }
const flowVerbs = { '创建任务':'创建了', '开始任务':'开始了', '完成事务任务':'完成了', '归档':'归档了' }
const verb = x => x.kind === 'FLOW' && Object.hasOwn(flowVerbs, x.content) ? flowVerbs[x.content] : ''
</script>
<template>
  <div class="feed">
    <el-empty v-if="!items?.length" description="暂无动态" :image-size="50" />
        <button v-for="(x, i) in items" :key="i" class="act" @click="$emit('open', { id: x.issue_id })">
          <span class="act-icon" :class="{progress:x.kind==='PROGRESS',done:verb(x)==='完成了'}">
            <el-icon><EditPen v-if="x.kind==='PROGRESS'"/><Plus v-else-if="verb(x)==='创建了'"/><Check v-else-if="verb(x)==='完成了'"/><ChatDotSquare v-else-if="x.kind==='COMMENT'"/><Switch v-else/></el-icon>
          </span>
          <span class="act-body"><span><b>{{ x.actor_name || '系统' }}</b> {{ verb(x) || ACT[x.kind] || '更新了' }} <strong>{{ x.task_name }}</strong></span>
            <span v-if="!verb(x) && x.content" class="txt">{{ plain(x.content) }}</span></span>
          <time :title="full(x.at)">{{ ago(x.at) }}</time>
        </button>
  </div>
</template>
<style scoped>
.feed{max-height:396px;overflow:auto;scrollbar-width:thin}
.act {position:relative;width:100%;border:none;text-align:left;padding:13px 6px;display:flex;align-items:flex-start;gap:14px;background:transparent;cursor:pointer;font:inherit;border-radius:10px;color:var(--el-text-color-regular)}
.act:hover {background:var(--el-fill-color-lighter)}
.act:not(:last-child)::after {content:'';position:absolute;width:1px;background:var(--line);top:49px;bottom:-10px;left:22px}
.act-icon {display:grid;place-items:center;flex:none;border-radius:50%;width:32px;height:32px;color:#557cc2;background:#6686c51a}
.act-icon.progress {background:var(--el-color-primary-light-9);color:var(--el-color-primary)}
.act-icon.done {background:var(--el-color-success-light-9);color:var(--el-color-success)}
.act-body {flex:1;min-width:0;padding-top:4px;font-size:13px;line-height:1.6;overflow-wrap:anywhere}
.act-body strong {color:var(--el-color-primary);font-weight:550}
.act time,.act .txt {font-size:12px;color:var(--muted);margin-top:3px}
.act .txt {display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}

</style>
