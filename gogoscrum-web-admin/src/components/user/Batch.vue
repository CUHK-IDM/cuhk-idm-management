<script setup>
import { computed, ref, watch } from 'vue'
import Papa from 'papaparse'
import { get, post } from '@/api/http'
import { ElMessage } from 'element-plus'
const emit = defineEmits(['done'])
const open = ref(false),
  projects = ref([]),
  project = ref(),
  rows = ref([]),
  result = ref([]),
  busy = ref(false)
const testing = ref(false)
const roleHint = computed(() => testing.value ? '产品经理、开发、测试或访客' : '产品经理、开发或访客')
const sample = computed(() => '用户名,姓名,小组,项目角色\ndev01,张三,研发一组,开发' +
  (testing.value ? '\nqa01,李四,公共支持组,测试' : '') + '\npd01,王五,,产品经理、开发')
watch(project, async (id, _, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  testing.value = false
  if (!id) return
  const { data } = await get('/api/projects/' + id + '/me')
  if (current) testing.value = data.menus.includes('cases')
})
// 项目角色可填多个，用顿号、逗号或分号分隔；「项目成员」按开发处理。项目经理和组长请在项目「成员与小组」中设置。
const ROLES = { 产品经理: 'PRODUCT', 开发: 'DEV', 测试: 'TEST', 访客: 'GUEST', 项目成员: 'DEV' }
const NAMES = { PRODUCT: '产品经理', DEV: '开发', TEST: '测试', GUEST: '访客' }
const parseRoles = (v) => [...new Set((v || '').split(/[、，,;；|\s]+/).filter(Boolean).map((x) => ROLES[x] || '?'))]
function closeDialog() {
  open.value = false
  result.value = []
}
async function show() {
  rows.value = []
  result.value = []
  project.value = null
  open.value = true
  projects.value = (await post('/api/projects/search', { page: 1, pageSize: 100 })).data.results
}
function download(data, file) {
  const a = document.createElement('a')
  a.href = URL.createObjectURL(new Blob(['\uFEFF' + data], { type: 'text/csv;charset=utf-8' }))
  a.download = file
  a.click()
  setTimeout(() => URL.revokeObjectURL(a.href), 1000)
}
async function pick(e) {
  if (!e.target.files?.length) return
  const parsed = Papa.parse(await e.target.files[0].text(), { header: true, skipEmptyLines: 'greedy' })
  if (parsed.errors.length || !parsed.meta.fields.includes('用户名') || !parsed.meta.fields.includes('姓名')) {
    rows.value = []
    ElMessage.error('请使用 UTF-8 编码的模板，检查表头与列数')
    return
  }
  const bad = parsed.data.find((r) => {
    const roles = parseRoles(r.项目角色)
    return roles.includes('?') || (!testing.value && roles.includes('TEST')) || (roles.includes('GUEST') && roles.length > 1)
  })
  if (bad) {
    rows.value = []
    ElMessage.error('「' + (bad.用户名 || '') + '」的项目角色有误，可填' + roleHint.value + '，访客不能与其他角色同时填写')
    return
  }
  rows.value = parsed.data.map((r) => ({
    username: r.用户名.trim(),
    nickname: r.姓名.trim(),
    team: r.小组?.trim(),
    role: parseRoles(r.项目角色).includes('GUEST') ? 'GUEST' : 'DEVELOPER',
    roles: parseRoles(r.项目角色).length ? parseRoles(r.项目角色) : ['DEV']
  }))
}
async function save() {
  busy.value = true
  try {
    result.value = (await post('/api/users/batch', { rows: rows.value, projectId: project.value || null })).data
    emit('done')
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-button type="primary" text icon="Upload" @click="show">批量导入</el-button>
  <el-dialog
    v-if="open"
    :model-value="true"
    append-to-body
    title="批量创建账号"
    @close="closeDialog"
    width="min(720px,94vw)"
    :close-on-click-modal="false">
    <template v-if="!result.length"
      ><p>请先选择项目，再上传 UTF-8 CSV 文件。可填{{ roleHint }}。项目经理和组长请导入后在项目「成员与小组」中设置。不选项目时只创建账号。</p>
      <el-select clearable v-model="project" @change="rows = []" placeholder="只建账号，暂不加入项目" aria-label="加入项目"
        ><el-option v-for="p in projects" :key="p.id" :value="p.id" :label="p.name"
      /></el-select>
      <p style="margin: 16px 0">
        <input :key="project" type="file" accept=".csv" @change="pick" /><el-button
          link
          type="primary"
          @click="download(sample, '成员模板.csv')"
          >下载模板</el-button
        >
      </p>
      <el-table :data="rows" max-height="300"
        ><el-table-column prop="username" label="用户名" /><el-table-column
          prop="nickname"
          label="姓名" /><el-table-column prop="team" label="小组" /><el-table-column label="项目角色"
          ><template #default="{ row }">{{ row.roles.map((r) => NAMES[r]).join('、') }}</template></el-table-column
        ></el-table
      >
    </template>
    <template v-else
      ><el-alert type="warning" title="临时密码只显示一次。请分别交给成员，妥善保管并及时删除下载文件。" />
      <el-table max-height="300" :data="result"
        ><el-table-column prop="username" label="用户名" /><el-table-column
          prop="nickname"
          label="姓名" /><el-table-column prop="password" label="临时密码" width="230" /></el-table
    ></template>
    <template #footer
      ><el-button @click="closeDialog">关闭</el-button>
      <el-button
        v-if="result.length"
        type="primary"
        @click="download(Papa.unparse(result, { escapeFormulae: true }), '临时账号.csv')"
        >下载临时密码</el-button
      >
      <el-button v-else :disabled="!rows.length" :loading="busy" type="primary" @click="save"
        >创建 {{ rows.length }} 个账号</el-button
      ></template
    >
  </el-dialog>
</template>
