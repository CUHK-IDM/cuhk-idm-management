<script setup>
import { ref, reactive, computed } from 'vue'
import { api, usePeople, changed } from './core'
import Attach from './Attach.vue'
import { ElMessage } from 'element-plus'
const props = defineProps({
  base: String,
  topic: String,
  parent: Object,
  cite: String,
  options: Array,
  categories: Array
})
const emit = defineEmits(['done', 'cancel'])
const people = usePeople()
const blank = () => ({
  category: '技术方案',
  title: '',
  body: '',
  selected: props.cite ? [props.cite] : [],
  mentions: [],
  files: []
})
const form = reactive(blank())
const busy = ref(false)
const groups = { TASK: '工作任务', REQ: '需求', NODE: '计划节点', EVENT: '项目事件' }
const grouped = computed(() =>
  Object.keys(groups)
    .map((k) => ({ label: groups[k], items: props.options.filter((x) => x.kind === k) }))
    .filter((g) => g.items.length)
)
async function submit() {
  if (busy.value) return
  if (!form.body.trim() || (!props.topic && !form.title.trim())) return ElMessage.warning('请填写标题和正文')
  busy.value = true
  try {
    const refs = form.selected.map((key) => props.options.find((r) => r.kind + '-' + r.id === key))
    if (refs.some((r) => !r)) return ElMessage.warning('引用已失效，请移除后重新选择')
    const result = await api.post(props.base + (props.topic ? '/' + props.topic + '/posts' : ''), {
      title: form.title,
      category: form.category,
      body: form.body,
      parentId: props.parent?.id,
      mentions: form.mentions,
      refs: refs.map(({ kind, id }) => ({ kind, id })),
      fileIds: form.files.map((x) => x.id)
    })
    Object.assign(form, blank())
    changed()
    emit('done', props.topic || result.id)
  } catch {
    /* API 已提示，保留草稿 */
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="editor">
    <div v-if="!topic" class="fields">
      <el-select v-model="form.category" aria-label="话题分类"
        ><el-option v-for="x in categories" :key="x" :value="x"
      /></el-select>
      <el-input v-model="form.title" placeholder="话题标题" maxlength="120" />
    </div>
    <div v-if="parent" class="target">
      回复 {{ parent.author_name }} <el-button link @click="emit('cancel')">取消指定回复</el-button>
    </div>
    <el-input
      v-model="form.body"
      type="textarea"
      :rows="topic ? 3 : 5"
      maxlength="5000"
      show-word-limit
      :placeholder="topic ? '写下你的回复' : '描述背景和希望确认的问题'" />
    <small>全项目可读。请用下方引用关联需求，避免在正文、标题和附件中泄露受限内容。</small>
    <div class="fields pair">
      <el-select
        v-model="form.selected"
        multiple
        filterable
        :multiple-limit="10"
        clearable
        placeholder="引用需求、任务或节点"
        aria-label="引用项目内容">
        <el-option-group v-for="g in grouped" :key="g.label" :label="g.label"
          ><el-option v-for="r in g.items" :key="r.kind + '-' + r.id" :label="r.label" :value="r.kind + '-' + r.id"
        /></el-option-group>
      </el-select>
      <el-select
        v-model="form.mentions"
        multiple
        filterable
        clearable
        :multiple-limit="20"
        placeholder="@ 提醒项目成员"
        aria-label="提醒项目成员">
        <el-option
          v-for="u in people"
          :key="u.user_id"
          :value="u.user_id"
          :label="u.nickname + '（' + u.username + '）'" />
      </el-select>
    </div>
    <Attach v-model="form.files" hint="图片或附件，单个不超过 50 MB" />
    <div class="end">
      <el-button type="primary" :loading="busy" @click="submit">{{ topic ? '发送回复' : '发布话题' }}</el-button>
    </div>
  </div>
</template>
<style scoped>
.editor {
  display: grid;
  gap: 12px;
  min-width: 0;
}
.fields {
  display: grid;
  grid-template-columns: 135px minmax(0, 1fr);
  gap: 10px;
}
.pair {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
.end {
  text-align: right;
}
.target {
  font-size: 13px;
  color: var(--el-color-primary);
}
small {
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}
@media (max-width: 700px) {
  .fields {
    grid-template-columns: 1fr;
  }
}
</style>
