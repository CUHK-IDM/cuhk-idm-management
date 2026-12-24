<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { get, post, put, del, projectPath, fmt } from './shared'

const emit=defineEmits(['changed'])
const props = defineProps({ projectId: String, writable: Boolean })
const url = projectPath(props.projectId) + '/knowledge/links'
const rows = ref([]),
  keyword = ref(''),
  total = ref(0),
  page = ref(1)
const draft = ref(),
  busy = ref(false),
  loading = ref(false)
let serial = 0
function edit(row) {
  draft.value = row ? { ...row } : { name: '', url: '', accessCode: '' }
}
defineExpose({ edit })
async function load(reset = false) {
  if (reset) page.value = 1
  const request = ++serial
  loading.value = true
  try {
    const { data } = await get(url, { params: { keyword: keyword.value, page: page.value } })
    if (request !== serial) return
    rows.value = data.items
    total.value = Number(data.total)
    if (!rows.value.length && page.value > 1) {
      page.value--
      await load()
    }
  } finally {
    if (request === serial) loading.value = false
  }
}
onMounted(() => load())
function valid(value) {
  if (!/^https?:\/\//i.test(value) || /[\s\\]/.test(value)) return false
  try {
    const u = new URL(value)
    return !!u.hostname && !u.username && !u.password
  } catch {
    return false
  }
}
async function save() {
  const i = draft.value
  if (busy.value) return
  if (!i.name.trim()) return ElMessage.warning('请填写资料名称')
  if (!valid(i.url.trim())) return ElMessage.warning('请填写完整的 http 或 https 分享链接')
  busy.value = true
  try {
    const body = { name: i.name.trim(), url: i.url.trim(), accessCode: i.accessCode?.trim(), revision: i.revision }
    if (i.id) await put(url + '/' + i.id, body)
    else await post(url, body)
    draft.value = null
    keyword.value = ''
    await load(true)
    emit('changed')
    ElMessage.success('网盘链接已保存')
  } finally {
    busy.value = false
  }
}
async function remove(i) {
  const ok = await ElMessageBox.confirm('从知识库移除「' + i.name + '」？网盘中的原文件会保留。', '移除链接', {
    confirmButtonText: '移除',
    cancelButtonText: '取消',
    type: 'warning'
  })
    .then(() => true)
    .catch(() => false)
  if (!ok) return
  await del(url + '/' + i.id, { params: { revision: i.revision } })
  await load()
  emit('changed')
}
async function copy(row) {
  const text = row.url + (row.accessCode ? '\n提取码 ' + row.accessCode : '')
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(row.accessCode ? '链接和提取码已复制' : '链接已复制')
  } catch {
    ElMessageBox.prompt('选中下方内容后手动复制', '复制网盘链接', {
      inputValue: text,
      inputType: 'textarea',
      showCancelButton: false,
      confirmButtonText: '关闭'
    }).catch(() => {})
  }
}
</script>
<template>
  <div class="delivery-tools">
    <el-input v-model="keyword" clearable prefix-icon="Search" placeholder="搜索网盘链接名称"
      style="width: min(100%, 270px)" @input="load(true)" />
    <span class="delivery-muted">{{ total }} 项</span>
  </div>
  <el-table v-loading="loading" :data="rows" :empty-text="keyword ? '没有匹配的链接' : '还没有网盘链接'">
    <el-table-column label="名称" min-width="235">
      <template #default="{ row }">
        <a v-if="valid(row.url)" :href="row.url" target="_blank" rel="noopener noreferrer" class="drive-link">
          <el-icon><Link /></el-icon> {{ row.name }} <el-icon><TopRight /></el-icon>
        </a>
        <span v-else>{{ row.name }}</span>
        <div class="delivery-muted address">{{ row.url }}</div>
      </template>
    </el-table-column>
    <el-table-column label="提取码" width="110" show-overflow-tooltip>
      <template #default="{ row }">{{ row.accessCode || '—' }}</template>
    </el-table-column>
    <el-table-column label="更新人" prop="nickname" width="116" />
    <el-table-column label="更新时间" width="175">
      <template #default="{ row }">{{ fmt(row.updated_time) }}</template>
    </el-table-column>
    <el-table-column label="操作" :width="writable ? 200 : 94" fixed="right">
      <template #default="{ row }">
        <div class="link-actions">
          <el-button link type="primary" @click="copy(row)">复制链接</el-button>
          <el-button v-if="row.canEdit" link @click="edit(row)">编辑</el-button>
          <el-button v-if="row.canEdit" link type="danger" @click="remove(row)">移除</el-button>
        </div>
      </template>
    </el-table-column>
  </el-table>
  <el-pagination
    v-model:current-page="page"
    hide-on-single-page
    layout="prev,pager,next"
    :total="total"
    :page-size="30"
    @current-change="load()" />
  <el-dialog
    v-if="draft"
    :model-value="true"
    :title="draft.id ? '编辑网盘链接' : '添加网盘链接'"
    width="min(480px,92vw)"
    @close="draft = null"
    append-to-body>
    <el-form label-position="top" @submit.prevent>
      <el-form-item label="资料名称" required
        ><el-input v-model="draft.name" placeholder="填写资料名称" maxlength="128"
      /></el-form-item>
      <el-form-item label="分享链接" required
        ><el-input v-model="draft.url" placeholder="粘贴网盘分享链接" maxlength="2048"
      /></el-form-item>
      <el-form-item label="提取码（选填）"
        ><el-input v-model="draft.accessCode" maxlength="64" placeholder="网盘要求提取码时填写"
      /></el-form-item>
      <div class="delivery-muted">项目成员和访客都能看到链接及提取码。文件访问权限由网盘控制。</div>
    </el-form>
    <template #footer>
      <el-button @click="draft = null">取消</el-button>
      <el-button type="primary" :loading="busy" @click="save">保存链接</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
.link-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}
.link-actions .el-button {
  margin: 0;
}
.drive-link {
  color: var(--el-color-primary);
  text-decoration: none;
  overflow-wrap: anywhere;
}
.drive-link:hover {
  text-decoration: underline;
}
.address {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}
</style>
