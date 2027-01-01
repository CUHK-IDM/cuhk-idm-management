<script setup>
import {computed,ref} from 'vue'
import {useRoute} from 'vue-router'
import {ElMessage} from 'element-plus'
import {fileApi} from '@/api/file'
import MeetingPicker from './MeetingPicker.vue'
import {supplement} from './meetingOriginals'

const props=defineProps({node:Object,allowAdd:Boolean,compact:Boolean})
const emit=defineEmits(['saved'])
const project=useRoute().params.projectId
const extra=ref([]), invalid=ref(false), saving=ref(false), editing=ref(false)
const preview=ref(null)
const archive=computed(()=>props.node.archive)
const url=f=>f.url_prefix+f.full_path
async function download(file){
  const {data}=await fileApi.getFileBlob(url(file))
  const a=document.createElement('a')
  a.href=URL.createObjectURL(data)
  a.download=file.name
  a.click()
  setTimeout(()=>URL.revokeObjectURL(a.href),10000)
}
async function save(){
  if (saving.value || invalid.value || !extra.value.length) return
  saving.value=true
  try {
    const result=await supplement(project,props.node.id,extra.value)
    ElMessage.success('已归档 '+result.added+' 份，跳过重复 '+result.skipped+' 份')
    extra.value=[]
    editing.value=false
    emit('saved')
  } catch(e){
    ElMessage.error(e.data?.errors?.[0]?.message || '未能确认归档结果，请检查原件列表后重试')
  } finally { saving.value=false }
}
</script>

<template>
  <div v-if="archive || allowAdd" class="originals">
    <div class="heading">
      <b>会议原件<span v-if="archive"> · {{ archive.files.length }}</span></b>
      <router-link v-if="archive" :to="{name:'Knowledge',params:{projectId:project},query:{folder:archive.id}}">打开知识库目录 ↗</router-link>
      <el-button v-if="allowAdd" link type="primary" :disabled="saving" @click="editing=!editing">{{ editing?'收起':'补传原件' }}</el-button>
    </div>
    <div v-if="archive && !compact">
      <div class="location">会议交流 / {{ archive.name }}</div>
      <div v-for="f of archive.files" :key="f.id" class="document">
        <span>{{ f.name }}</span>
        <el-button v-if="['PDF','IMAGE'].includes(f.type)" link type="primary" @click="preview=f">预览</el-button>
        <el-button link type="primary" @click="download(f)">下载</el-button>
      </div>
    </div>
    <div v-if="editing && allowAdd">
      <MeetingPicker :title="node.name" :disabled="saving" :files="extra" @change="extra=$event" @invalid="invalid=$event"/>
      <small>原件对知识库读者可见，包括有阅读权限的访客。每次最多 20 份、合计 45 MB。</small>
      <el-button size="small" type="primary" :loading="saving" :disabled="invalid || !extra.length" @click="save">归档到知识库</el-button>
    </div>
    <el-dialog v-if="preview" :model-value="true" :title="preview.name" width="min(880px,94vw)" append-to-body @close="preview=null">
      <iframe v-if="preview.type==='PDF'" :src="url(preview)" title="会议文件预览" width="100%" height="540"/>
      <img v-else :src="url(preview)" :alt="preview.name" style="max-width:100%;max-height:67vh"/>
      <template #footer><el-button @click="download(preview)">下载原件</el-button></template>
    </el-dialog>
  </div>
</template>
<style scoped>
.originals{padding:10px 12px;margin-top:12px;border-radius:8px;background:var(--el-fill-color-light);font-size:13px;line-height:1.7;overflow-wrap:anywhere}
.heading,.document{display:flex;align-items:center;gap:8px}
.heading{flex-wrap:wrap}
.heading b,.document span{flex:1}
.document{margin-top:6px}
a{color:var(--el-color-primary)}
small,.location{display:block;color:var(--el-text-color-secondary);margin:5px 0}
</style>
