<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { ElMessageBox, ElMessage } from 'element-plus'
import Layout from './Layout.vue'
import { useTeam, options, can, post, put, del, projectPath } from './shared'
const { p, teams, members, me, team, refresh } = useTeam()
const current = ref(),
  main = ref(),
  selected = ref([])
const url = projectPath(p)
onMounted(() => window.addEventListener('members-edited', refresh))
onBeforeUnmount(() => window.removeEventListener('members-edited', refresh))
async function editTeam(t) {
  let { value } = await ElMessageBox.prompt('小组名称', t ? '修改小组' : '添加小组', {
    inputValue: t?.name || '',
    inputPattern: /\S+/,
    inputErrorMessage: '名称不能为空'
  })
  if (t) await put(url + '/teams/' + t.id, { name: value })
  else await post(url + '/teams', { name: value })
  await refresh()
}
async function remove(t) {
  await ElMessageBox.confirm('确认删除「' + t.name + '」？', '移除小组')
  await del(url + '/teams/' + t.id)
  await refresh()
}
function edit(m) {
  selected.value = options(m.teams)
  main.value = selected.value[0]
  current.value = m
}
async function save() {
  const m = current.value
  for (let id of options(m.teams))
    if (!selected.value.includes(id)) await del('/api/teams/' + id + '/members/' + m.user_id)
  let primary = selected.value.includes(main.value) ? main.value : selected.value[0]
  for (let id of selected.value) await post('/api/teams/' + id + '/members', { userId: m.user_id, main: id == primary })
  current.value = null
  await refresh()
  ElMessage.success('成员设置已更新')
}
</script>
<template>
  <Layout title="成员与小组" :caption="members.length + ' 位项目成员 · 小组共享项目数据，可跨组协作'">
    <template #actions
      ><el-button v-if="me" icon="User" @click="$bus.$emit('openInvitationDialog')">{{
        me.role === 'OWNER' ? '管理项目成员' : '成员信息与退出'
      }}</el-button>
      <el-button type="primary" v-if="can(me)" icon="Plus" @click="editTeam()">添加小组</el-button></template
    >
    <div class="groups">
      <div v-for="t in teams" :key="t.id" class="delivery-card">
        <b>{{ t.name }}</b>
        <p>{{ members.filter((m) => options(m.teams).includes(t.id)).length }} 人</p>
        <template v-if="can(me)"
          ><el-button link type="primary" @click="editTeam(t)">重命名</el-button>　<el-button link @click="remove(t)"
            >删除</el-button
          ></template
        >
      </div>
    </div>
    <el-table :data="members"
      ><el-table-column label="成员" min-width="145"
        ><template #default="{ row }"
          >{{ row.nickname }}
          <div class="delivery-muted">{{ row.username }}</div></template
        ></el-table-column
      >
      <el-table-column label="主小组"
        ><template #default="{ row }">{{ team(options(row.teams)[0]) }}</template></el-table-column
      >
      <el-table-column label="所属小组" min-width="160"
        ><template #default="{ row }">{{ options(row.teams).map(team).join('、') || '—' }}</template></el-table-column
      >
      <el-table-column label="项目身份" min-width="190"
        ><template #default="{ row }">{{
          !row.enabled ? '已停用' : row.role === 'OWNER' ? '项目负责人' : row.role === 'GUEST' ? '访客' : '项目成员'
        }}</template></el-table-column
      >
      <el-table-column v-if="can(me)" width="88"
        ><template #default="{ row }"
          ><el-button link type="primary" @click="edit(row)">设置</el-button></template
        ></el-table-column
      ></el-table
    >
    <el-dialog
      v-if="current"
      :model-value="true"
      @close="current = null"
      :title="current.nickname + ' · 小组设置'"
      width="min(510px,94vw)"
      append-to-body>
      <el-form label-position="top"
        ><el-form-item label="加入小组"
          ><el-select multiple v-model="selected"
            ><el-option v-for="t in teams" :key="t.id" :value="t.id" :label="t.name" /></el-select
        ></el-form-item>
        <el-form-item label="主小组"
          ><el-select v-model="main"
            ><el-option v-for="id in selected" :key="id" :value="id" :label="team(id)" /></el-select
        ></el-form-item>
      </el-form>
      <template #footer
        ><el-button @click="current = null">取消</el-button
        ><el-button type="primary" @click="save">保存</el-button></template
      ></el-dialog
    >
  </Layout>
</template>
<style scoped>
.groups {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 14px;
}
</style>
