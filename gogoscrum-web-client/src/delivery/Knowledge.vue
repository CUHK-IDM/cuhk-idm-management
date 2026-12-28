<script setup>
import { computed, ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { fileApi } from '@/api/file'
import { docApi } from '@/api/doc'
import uploader from '@/utils/uploader'
import { useMe } from '@/v3/core'
import { get, post, put, projectPath, fmt } from './shared'
import DriveLinks from './DriveLinks.vue'
import Layout from './Layout.vue'
const me = useMe(),
  route = useRoute(),
  p = route.params.projectId,
  router = useRouter(),
  root = projectPath(p) + '/knowledge'
const writable = computed(() => me.value.can.formal || me.value.admin)
const links = ref()
const isLinks = computed(() => route.query.tab === 'links')
const manager = ref(false), configState = ref(''), replaceInput = ref(), selectedConfig = ref()
const endpoint = root + '/startup/bailian'
const labels = {
  synced: '已同步到正式站配置文件',
  pending: '等待同步，系统每分钟重试',
  invalid: '请核对文件来源、格式和重名情况，正式站保留上次配置',
  disabled: '此环境未启用正式站同步',
  unknown: '暂时无法核对同步状态'
}
function isOps(id) {
  return folders.value.some(f => f.id === id && !f.parent_id && f.name === '05 部署运维')
}
function isConfig(row) {
  return manager.value && row.name === 'MissGEL.env' && row.full_path && isOps(row.parent_id)
}
async function checkSync() {
  try {
    configState.value = (await get(endpoint + '/state')).data.state
  } catch {
    configState.value = 'unknown'
  }
}
async function replaceConfig(event) {
  const file = event.target.files[0], row = selectedConfig.value
  event.target.value = ''
  if (!file || !row || busy.value) return
  if (!file.size || file.size > 8192) return ElMessage.warning('请选择 8 KiB 以内的非空配置文件')
  if (!(await ElMessageBox.confirm('将替换知识库中的 MissGEL.env，并同步至正式站。请确认工作空间、应用及密钥已核对。', '替换百炼配置',
    { confirmButtonText: '替换并同步', cancelButtonText: '取消', type: 'warning' }).then(() => true).catch(() => false))) return
  const form = new FormData()
  form.append('id', row.id)
  form.append('previous', row.full_path)
  form.append('file', file)
  busy.value = true
  try {
    await post(endpoint + '/replace', form)
    ElMessage.success('百炼配置已替换，请查看同步状态')
  } finally {
    busy.value = false
    await load()
  }
}
function switchTab(tab) {
  if ((tab === 'links') === isLinks.value) return
  router.push({ name: 'Knowledge', query: { ...route.query, tab: tab === 'links' ? 'links' : undefined } })
}
function up() {
  const current = folders.value.find((f) => f.id === folder)
  go(current?.parent_id)
}
const folder = route.query.folder || null,
  kind = ref(''),
  keyword = ref(''),
  sort = ref('name'),
  page = ref(1),
  rows = ref([]),
  total = ref(0),
  folders = ref([]),
  change = ref(),
  busy = ref(false),
  upload = ref(),
  preview = ref()
const types = {
  LINK: '网盘链接',
  FOLDER: '文件夹',
  DOC: '在线文档',
  PDF: 'PDF',
  IMAGE: '图片',
  WORD: 'Word',
  EXCEL: 'Excel',
  PPT: 'PPT',
  VIDEO: '视频',
  AUDIO: '音频',
  ZIP: 'ZIP',
  RAR: 'RAR',
  OTHER: '其他文件'
}
function trail(id) {
  const out = [],
    seen = new Set()
  while (id && !seen.has(id)) {
    seen.add(id)
    const f = folders.value.find((f) => f.id === id)
    if (!f) break
    out.unshift(f)
    id = f.parent_id
  }
  return out
}
function path(id) {
  return ['全部资料', ...trail(id).map((i) => i.name)].join(' / ')
}
function goRoot() {
  keyword.value = ''
  kind.value = ''
  if (folder) go()
  else load(true)
}
function go(id) {
  router.push({ name: 'Knowledge', params: { projectId: p }, query: id ? { folder: id } : {} })
}
let serial = 0
async function load(reset = false) {
  if (reset) page.value = 1
  const token = ++serial
  const { data } = await get(root, {
    params: { folderId: folder, kind: kind.value, keyword: keyword.value, sort: sort.value, page: page.value }
  })
  if (serial !== token) return
  folders.value = data.folders
  rows.value = data.items
  manager.value = !!data.manageBailian
  if (rows.value.some(isConfig)) await checkSync()
  if (serial !== token) return
  total.value = Number(data.total)
  if (!isLinks.value && route.query.category) {
    const f = data.folders.find((i) => i.name.startsWith(route.query.category + ' '))
    if (f) router.replace({ name: 'Knowledge', query: { folder: f.id } })
  }
  if (page.value > 1 && !rows.value.length) {
    page.value--
    await load()
  }
}
onMounted(() => {
  load()
})
function doc(id) {
  router.push({ name: 'DocDetails', params: { docId: id }, query: folder ? { folder } : {} })
}
async function copyShare(row) {
  const value = row.share_url + (row.access_code ? '\n提取码 ' + row.access_code : '')
  try {
    await navigator.clipboard.writeText(value)
    ElMessage.success('已复制')
  } catch {
    await ElMessageBox.prompt('请手动复制', '复制网盘链接', {
      inputValue: value,
      inputType: 'textarea',
      showCancelButton: false
    })
  }
}
async function open(i, download = false) {
  if (i.kind === 'LINK') {
    if (/^https?:\/\//i.test(i.share_url)) window.open(i.share_url, '_blank', 'noopener,noreferrer')
    return
  }
  if (i.kind === 'FOLDER') return go(i.id)
  if (i.kind === 'DOC') return doc(i.id)
  const url = i.url_prefix + i.full_path
  if (!download && ['IMAGE', 'VIDEO', 'AUDIO', 'PDF'].includes(i.kind)) {
    preview.value = { ...i, url }
    return
  }
  const res = await fileApi.getFileBlob(url)
  const a = document.createElement('a')
  a.href = URL.createObjectURL(res.data)
  a.download = i.name
  a.click()
  setTimeout(() => URL.revokeObjectURL(a.href), 10000)
}
async function save() {
  const i = change.value
  if (!i.name?.trim()) return ElMessage.warning('请填写名称')
  busy.value = true
  try {
    if (i.id)
      await put(root + '/' + i.kind + '/' + i.id, { name: i.name, folderId: i.parent_id || null, revision: i.revision })
    else
      await fileApi.save({
        name: i.name,
        folder: true,
        projectId: p,
        targetType: 'PROJECT_FILE',
        parent: i.parent_id ? { id: i.parent_id } : null
      })
    change.value = null
    await load(true)
  } finally {
    busy.value = false
  }
}
async function send(e) {
  const files = Array.from(e.target.files)
  e.target.value = ''
  if (manager.value && isOps(folder) && files.some(f => f.name === 'MissGEL.env')) {
    const { data } = await get(root, { params: { keyword: 'MissGEL.env', size: 100 } })
    if (data.items.some(isConfig)) return ElMessage.warning('配置已存在，请点击 MissGEL.env 旁的「替换配置」')
  }
  busy.value = true
  try {
    for (const f of files) {
      const a = await uploader.initUploadParams(f, p, 'PROJECT_FILE')
      const fullPath = await uploader.upload(f, a)
      await fileApi.save({
        name: f.name,
        fullPath: fullPath || a.targetFileUrl,
        projectId: p,
        targetType: 'PROJECT_FILE',
        size: f.size,
        folder: false,
        type: uploader.getFileType(f.type),
        storageProvider: a.provider,
        urlPrefix: a.urlPrefix,
        parent: folder ? { id: folder } : null
      })
    }
    ElMessage.success('已上传 ' + files.length + ' 个文件')
  } finally {
    busy.value = false
    await load(true)
  }
}
async function remove(i) {
  if (
    !(await ElMessageBox.confirm('确认删除「' + i.name + '」？', '删除资料', { type: 'warning' })
      .then(() => true)
      .catch(() => false))
  )
    return
  await (i.kind === 'DOC' ? docApi : fileApi).delete(i.id)
  await load()
}
</script>
<template>
  <Layout
    title="知识库"
    :caption="isLinks ? '文件保存在原网盘，点击名称打开分享页。' : '成员可维护自己创建的资料。项目经理和管理员可维护全部资料。'">
    <template #actions v-if="writable">
      <el-button v-if="isLinks" type="primary" icon="Plus" @click="links.edit()">添加网盘链接</el-button>
      <template v-else
        ><el-button icon="FolderAdd" @click="change = { parent_id: folder }">新建文件夹</el-button
        ><input ref="upload" type="file" multiple hidden @change="send" /><el-button
          icon="Upload"
          :loading="busy"
          @click="upload.click()"
          >上传文件</el-button
        ><el-button type="primary" icon="Plus" @click="doc('new')">新建文档</el-button></template
      >
    </template>
    <el-tabs :model-value="isLinks ? 'links' : 'files'" @tab-change="switchTab">
      <el-tab-pane name="files" label="项目资料" />
      <el-tab-pane name="links" label="网盘链接" />
    </el-tabs>
    <div v-if="!isLinks" class="delivery-tools">
      <el-input
        prefix-icon="Search"
        v-model="keyword"
        placeholder="搜索文件、文档、文件夹和网盘名称"
        clearable
        style="width: min(100%, 270px)"
        @input="load(true)" />
      <el-select v-model="kind" clearable placeholder="全部类型" @change="load(true)"
        ><el-option v-for="(v, k) in types" :key="k" :label="v" :value="k"
      /></el-select>
      <el-select v-model="sort" @change="load(true)"
        ><el-option label="按名称排序" value="name" /><el-option label="最近更新" value="recent"
      /></el-select>
    </div>
    <DriveLinks
      v-if="isLinks"
      ref="links"
      :project-id="p"
      :writable="writable"
      @changed="load(true)" />
    <template v-else>
      <input v-if="manager" ref="replaceInput" type="file" hidden @change="replaceConfig" />
      <div class="delivery-tools">
        <el-button v-if="folder && !keyword" icon="Back" @click="up">返回上一级</el-button>
        <el-link v-if="!keyword" @click="goRoot">全部资料</el-link>
        <template v-for="f in keyword ? [] : trail(folder)" :key="f.id"
          ><span>/</span><el-link @click="go(f.id)">{{ f.name }}</el-link></template
        >
        <span v-if="keyword" class="delivery-muted">全项目搜索结果</span
        ><span class="delivery-muted">{{ total }} 项</span>
      </div>
      <el-table
        :data="rows"
        :empty-text="keyword ? '没有匹配的资料' : '暂无资料'"
        @row-click="(i) => open(i)"
        style="cursor: pointer">
        <el-table-column label="名称" min-width="220"
          ><template #default="{ row }"
            ><el-icon
              size="18"
              :color="row.kind === 'FOLDER' ? '#d9a03e' : '#008577'"
              style="vertical-align: middle; margin-right: 10px"
              ><component
                :is="
                  row.kind === 'LINK'
                    ? 'Link'
                    : row.kind === 'FOLDER'
                      ? 'FolderOpened'
                      : row.kind === 'DOC'
                        ? 'Document'
                        : 'Files'
                " /></el-icon
            >{{ row.name }}
            <div v-if="isConfig(row)" class="delivery-muted" @click.stop>
              {{ labels[configState] || '正在核对同步状态' }}
              <el-button link type="primary" :disabled="busy" @click="checkSync">刷新</el-button>
            </div>
            <div v-if="keyword" class="delivery-muted">
              {{ row.kind === 'LINK' ? '网盘链接' : path(row.parent_id) }}
            </div></template
          ></el-table-column
        >
        <el-table-column label="类型" width="108"
          ><template #default="{ row }">{{ types[row.kind] }}</template></el-table-column
        >
        <el-table-column label="更新人" prop="nickname" width="104" /><el-table-column label="更新时间" width="170"
          ><template #default="{ row }">{{ fmt(row.updated_time) }}</template></el-table-column
        >
        <el-table-column label="操作" :width="rows.some(isConfig) ? 260 : 187"
          ><template #default="{ row }"
            ><div v-if="row.kind === 'LINK'" @click.stop>
              <el-button link type="primary" @click="copyShare(row)">复制链接</el-button>
              <span v-if="row.access_code" class="delivery-muted">提取码 {{ row.access_code }}</span>
            </div>
            <div v-else @click.stop>
              <el-button v-if="isConfig(row)" link type="primary" :disabled="busy"
                @click="selectedConfig = row; replaceInput.click()">替换配置</el-button>
              <el-button v-if="row.canEdit" link type="primary" @click="change = { ...row }">重命名 / 移动</el-button
              ><el-button v-if="!['DOC', 'FOLDER'].includes(row.kind)" link @click="open(row, true)">下载</el-button
              ><el-button v-if="row.canEdit" type="danger" link @click="remove(row)">删除</el-button>
            </div></template
          ></el-table-column
        >
      </el-table>
      <el-pagination
        style="margin-top: 16px"
        v-model:current-page="page"
        :page-size="30"
        :total="total"
        hide-on-single-page
        layout="prev,pager,next"
        @current-change="load()" />
    </template>
  </Layout>
  <el-dialog
    v-if="change"
    :model-value="true"
    @close="change = null"
    width="min(450px,92vw)"
    :title="change.id ? '重命名或移动' : '新建文件夹'">
    <el-form label-position="top"
      ><el-form-item label="名称"
        ><el-input v-model="change.name" maxlength="128" placeholder="输入名称"
      /></el-form-item>
      <el-form-item label="所在目录"
        ><el-select v-model="change.parent_id" placeholder="全部资料" filterable clearable
          ><el-option label="全部资料" value="" /><el-option
            v-for="f in folders"
            :key="f.id"
            :value="f.id"
            :label="path(f.id)"
            :disabled="trail(f.id).some((a) => a.id === change.id)" /></el-select></el-form-item
    ></el-form>
    <template #footer
      ><el-button @click="change = null">取消</el-button
      ><el-button type="primary" :loading="busy" @click="save">保存</el-button></template
    ></el-dialog
  >
  <el-dialog v-if="preview" :model-value="true" :title="preview.name" @close="preview = null" width="min(860px,96vw)">
    <img v-if="preview.kind === 'IMAGE'" :src="preview.url" style="max-width: 100%; max-height: 68vh" />
    <iframe v-else-if="preview.kind === 'PDF'" :src="preview.url" width="100%" height="530" title="PDF" />
    <video v-else :src="preview.url" controls style="width: 100%; max-height: 65vh" />
    <template #footer><el-button @click="open(preview, true)">下载</el-button></template></el-dialog
  >
</template>
