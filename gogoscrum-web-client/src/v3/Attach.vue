<script setup>
// 附件：上传到项目文件存储，v-model 为文件列表 [{id,name,url,size,type}]，提交时取 id。
import { ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import uploader from '@/utils/uploader.js'
import { fileApi } from '@/api/file.js'
const props = defineProps({
  modelValue: { type: Array, default: () => [] },
  readonly: Boolean,
  max: { type: Number, default: 20 },
  hint: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'remove'])
const route = useRoute()
const busy = ref(0)
async function send({ file }) {
  if (props.modelValue.length + busy.value >= props.max) return ElMessage.warning('附件最多 ' + props.max + ' 个')
  if (file.size > 50 * 1024 * 1024) return ElMessage.warning('单个附件不能超过 50 MB')
  busy.value++
  try {
    const params = await uploader.initUploadParams(file, route.params.projectId, 'ISSUE_ATTACHMENT')
    const path = await uploader.upload(file, params)
    const { data } = await fileApi.save({
      name: file.name,
      fullPath: path || params.targetFileUrl,
      type: uploader.getFileType(file.type || ''),
      size: file.size,
      projectId: route.params.projectId,
      targetType: 'ISSUE_ATTACHMENT',
      storageProvider: params.provider,
      urlPrefix: params.urlPrefix,
      folder: false
    })
    emit('update:modelValue', [
      ...props.modelValue,
      { id: String(data.id), name: data.name, size: data.size, type: data.type, url: (data.urlPrefix || '') + data.fullPath }
    ])
  } finally {
    busy.value--
  }
}
function remove(f) {
  emit('update:modelValue', props.modelValue.filter((x) => x.id !== f.id))
  emit('remove', f)
}
const size = (n) => (n > 1048576 ? (n / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(n / 1024)) + ' KB')
</script>
<template>
  <div class="v3-attach">
    <div v-for="f in modelValue" :key="f.id" class="file">
      <el-icon><Paperclip /></el-icon>
      <a :href="f.url" target="_blank" rel="noopener">{{ f.name }}</a>
      <span class="muted">{{ size(f.size || 0) }}</span>
      <el-button v-if="!readonly" link type="danger" size="small" :aria-label="'移除附件 ' + f.name" @click="remove(f)">移除</el-button>
    </div>
    <el-upload v-if="!readonly" :show-file-list="false" multiple :http-request="send">
      <el-button size="small" icon="Upload" :loading="busy > 0">上传附件</el-button>
      <template #tip><span class="muted tip">{{ hint || '支持截图、文档、日志等，单个不超过 50 MB' }}</span></template>
    </el-upload>
    <span v-else-if="!modelValue.length" class="muted">无附件</span>
  </div>
</template>
<style scoped>
.v3-attach .file { display: flex; align-items: center; gap: 6px; font-size: 13px; line-height: 26px; }
.v3-attach .file a { color: var(--el-color-primary); max-width: 360px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.tip { margin-left: 8px; }
.v3-attach :deep(.el-upload-list) { display: none; }
.v3-attach :deep(.el-upload) { display: inline-flex; }
.v3-attach :deep(.el-upload__tip) { display: inline; margin: 0; }
</style>
