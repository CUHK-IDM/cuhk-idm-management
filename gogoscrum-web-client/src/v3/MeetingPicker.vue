<script setup>
import {ref} from 'vue'
import {originalTypes,validateOriginals} from './meetingOriginals'
const props=defineProps({files:{type:Array,required:true},title:String,disabled:Boolean})
const emit=defineEmits(['change','invalid'])
const field=ref()
const warning=ref('')
function update(next){
  warning.value=validateOriginals(next)
  emit('invalid',!!warning.value)
  if (!warning.value) emit('change',next)
}
function select(e) {
  const additions=Array.from(e.target.files)
  e.target.value=''
  if(additions.length) update([...props.files,...additions])
}
</script>

<template>
  <div class="picker">
    <input ref="field" hidden type="file" :accept="originalTypes" :aria-label="'会议原件 · '+title" multiple :disabled="disabled" @change="select"/>
    <el-button :disabled="disabled" size="small" @click="field.click()">选择会议原件</el-button>
    <small>{{ files.length ? '已选 '+files.length+' 份' : '可多选纪要、发言记录及相关附件' }}</small>
    <div v-for="(f,i) of files" :key="i" class="file">
      <span>{{ f.name }} · {{ Math.ceil(f.size/1024) }} KB</span>
      <el-button link type="danger" :disabled="disabled" @click="update(files.filter((_,j)=>i!==j))">移除</el-button>
    </div>
    <div v-if="warning" role="alert">{{ warning }} <el-button link @click="update(files)">忽略此次选择</el-button></div>
  </div>
</template>
<style scoped>
.picker{margin:12px 0;overflow-wrap:anywhere}
small{color:var(--el-text-color-secondary);margin-left:10px}
.file{display:flex;align-items:center;justify-content:space-between;gap:10px;font-size:13px;margin-top:6px}
[role=alert]{color:var(--el-color-danger)}
</style>
