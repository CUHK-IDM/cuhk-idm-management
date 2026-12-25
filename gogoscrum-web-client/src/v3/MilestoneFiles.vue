<script setup>
import { ref, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { get } from '@/api/http'
const props = defineProps({ files: { type: Array, default: () => [] }, root: String, editable: Boolean, busy: Boolean })
const emit = defineEmits(['update:files'])
const preview = ref(null),
  loading = ref(false)
const types = {
  pdf: 'application/pdf',
  txt: 'text/plain',
  md: 'text/plain',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  png: 'image/png'
}
function select(e) {
  const files = [...props.files]
  for (const file of e.target.files) {
    if (files.length >= 3) {
      ElMessage.warning('最多 3 个附件')
      break
    }
    const ext = file.name.split('.').pop().toLowerCase()
    if (!file.name.includes('.') || !Object.hasOwn(types, ext)) {
      ElMessage.warning('请选择 PDF、TXT、MD、JPG 或 PNG 文件')
      continue
    }
    if (!file.size || file.size > 5242880) {
      ElMessage.warning('单个附件不能为空或超过 5 MB')
      continue
    }
    files.push({ name: file.name, mime: types[ext], file })
  }
  emit('update:files', files)
  e.target.value = ''
}
const url = (f) => '/api' + props.root + '/attachments/' + f.id
let seq = 0
function close() {
  seq++
  if (preview.value?.src) URL.revokeObjectURL(preview.value.src)
  preview.value = null
  loading.value = false
}
onBeforeUnmount(close)
async function show(f) {
  close()
  const token = seq
  loading.value = true
  try {
    const raw = f.file || (await get(url(f), { responseType: 'blob' })).data
    const text =
      f.mime === 'text/plain' ? new TextDecoder('utf-8', { fatal: true }).decode(await raw.arrayBuffer()) : null
    if (token !== seq) return
    preview.value = { ...f, text, src: URL.createObjectURL(new Blob([raw], { type: f.mime })) }
  } catch {
    if (token === seq) ElMessage.warning('附件无法预览，请检查格式和访问权限。文本文件请使用 UTF-8 编码。')
  } finally {
    if (seq === token) loading.value = false
  }
}
</script>
<template>
  <div v-if="files.length || editable" class="file-list">
    <div class="file-row" v-for="(f, i) in files" :key="f.id || i">
      <button type="button" class="filename" :title="'预览 ' + f.name" :disabled="loading" @click="show(f)">
        <el-icon><Document /></el-icon>{{ f.name }}
      </button>
      <a v-if="f.id" :href="url(f)" :download="f.name">下载</a>
      <button
        type="button"
        v-if="editable"
        :disabled="busy"
        class="remove"
        @click="
          emit(
            'update:files',
            files.filter((_, j) => i !== j)
          )
        ">
        移除
      </button>
    </div>
    <label class="pick" v-if="editable && files.length < 3"
      >＋ 添加附件<input type="file" multiple accept=".pdf,.txt,.md,.jpg,.jpeg,.png" :disabled="busy" @change="select"
    /></label>
    <el-dialog
      v-if="preview"
      :title="preview.name"
      :model-value="true"
      width="min(850px,95vw)"
      top="7vh"
      append-to-body
      @closed="close">
      <pre v-if="preview.text !== null" class="reading">{{ preview.text }}</pre>
      <iframe
        v-else-if="preview.mime === 'application/pdf'"
        :src="preview.src"
        title="PDF 预览"
        width="100%"
        height="510"
        style="max-height: 62vh; border: 0" />
      <img
        v-else
        :src="preview.src"
        :alt="preview.name"
        style="display: block; margin: auto; max-width: 100%; max-height: 62vh" />
      <template #footer><a class="download" :href="preview.src" :download="preview.name">下载原文件</a></template>
    </el-dialog>
  </div>
</template>
<style scoped>
.file-list {
  margin: 7px auto;
  max-width: 100%;
  display: grid;
  gap: 5px;
}
.file-row {
  display: flex;
  align-items: center;
  gap: 10px;
  background: #f3f7fa;
  border-radius: 6px;
  line-height: 1.6;
  padding: 5px 8px;
  min-width: 0;
}
.file-row a,
.file-row button,
.download,
.pick {
  color: #00796c;
  border: none;
  background: none;
  cursor: pointer;
  font-size: 13px;
  text-decoration: none;
  white-space: nowrap;
  padding: 0;
}
.file-row .filename {
  color: #345471;
  overflow: hidden;
  text-overflow: ellipsis;
  text-align: left;
  flex: 1;
}
.filename .el-icon {
  margin-right: 4px;
  vertical-align: middle;
}
.file-row .remove {
  color: #ba493a;
}
.pick {
  position: relative;
  justify-self: start;
  border: 1px dashed #8ac6ba;
  padding: 2px 12px;
  border-radius: 6px;
}
.pick input {
  position: absolute;
  opacity: 0;
  inset: 0;
  width: 100%;
  cursor: pointer;
}
.reading {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.8;
  max-height: 60vh;
  overflow: auto;
  padding: 16px;
  background: #f5f8fa;
  margin: 0;
}
</style>
