<script setup>
import { useRoute } from 'vue-router'
import { ref } from 'vue'
import { ElMessageBox, ElMessage } from 'element-plus'
import { api, changed, useMe } from './core'
const props = defineProps({ kind:String, id:String })
const emit = defineEmits(['removed'])
const me = useMe(), route = useRoute(), busy = ref(false)
async function remove() {
  const url = '/projects/' + route.params.projectId + '/removal/' + props.kind + '/' + props.id
  busy.value = true
  try {
    const plan = await api.get(url)
    const scope = props.kind === 'requirements' ? '需求及其关联的 ' + plan.tasks + ' 项任务' : '任务'
    const message = '将永久删除「' + plan.name + '」的' + scope + '，同时清除进展、成果和相关记录。此操作无法撤销。'
    const ok = await ElMessageBox.confirm(message, '确认永久删除', {type:'warning',confirmButtonText:'永久删除',cancelButtonText:'取消',confirmButtonClass:'el-button--danger',closeOnClickModal:false}).then(()=>true,()=>false)
    if (!ok) return
    await api.del(url, {version:plan.version})
    emit('removed')
    changed()
    ElMessage.success('已删除')
  } finally { busy.value=false }
}
</script>
<template>
  <el-button v-if="me.admin" type="danger" text :loading="busy" @click="remove">{{ kind==='requirements'?'删除需求':'删除任务' }}</el-button>
</template>
