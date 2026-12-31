<script setup>
import { ref, reactive } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, changed, loadPeople, loadMe } from './core'
import { projectApi } from '@/api/project'
import { getCurrentInstance } from 'vue'
const bus = getCurrentInstance().proxy.$bus
const route = useRoute()
const emit = defineEmits(['added'])
const visible = ref(false), saving = ref(false), candidates = ref([]), mode = ref('existing')
const form = reactive({ userId:'', username:'', nickname:'', password:'' })
const reset = () => Object.assign(form,{userId:'',username:'',nickname:'',password:''})
async function open() {
  reset()
  mode.value = 'existing'
  candidates.value = await api.get('/projects/' + route.params.projectId + '/member-candidates')
  visible.value = true
}
async function add() {
  if (saving.value) return
  const existing = mode.value === 'existing'
  if (existing && !form.userId) return ElMessage.warning('请选择已有账号')
  if (!existing && !/^[\w.@-]{2,40}$/.test(form.username)) return ElMessage.warning('用户名为 2 至 40 位字母、数字或 _ . @ -')
  if (!existing && (form.password.length < 6 || new TextEncoder().encode(form.password).length > 72))
    return ElMessage.warning('初始密码至少 6 位，最多 72 字节')
  const p = route.params.projectId
  saving.value = true
  try {
    await api.post('/projects/' + p + '/enroll', existing ? {userId:form.userId} :
      {username: form.username, nickname:form.nickname.trim(), password:form.password})
    visible.value = false
    reset()
    ElMessage.success(existing ? '成员已加入项目' : '账号已创建并加入项目，首次登录需修改密码')
    changed()
    const {data} = await projectApi.getById(p)
    if (route.params.projectId !== p) return
    bus.$emit('projectMemberUpdate', data.projectMembers)
    emit('added',data.projectMembers)
    await Promise.all([loadMe(p,true),loadPeople(p,true)])
  } finally { saving.value = false }
}
</script>
<template>
  <el-button type="primary" icon="Plus" @click="open">添加成员</el-button>
  <el-dialog title="添加项目成员" v-model="visible" width="min(460px,94vw)" append-to-body destroy-on-close :close-on-click-modal="false" @closed="reset">
    <el-radio-group v-model="mode" @change="reset">
      <el-radio-button value="existing">已有账号</el-radio-button>
      <el-radio-button value="new">注册新账号</el-radio-button>
    </el-radio-group>
    <el-form label-position="top" style="margin-top:20px" @submit.prevent>
      <el-form-item v-if="mode==='existing'" label="选择平台账号" required>
        <el-select v-model="form.userId" filterable placeholder="搜索姓名或用户名" no-data-text="暂无可添加账号，可切换至注册新账号">
          <el-option v-for="person in candidates" :key="person.id" :value="person.id" :label="(person.nickname || person.username) + ' · ' + person.username" />
        </el-select>
      </el-form-item>
      <template v-else>
        <el-form-item label="用户名" required><el-input v-model.trim="form.username" autocomplete="off" maxlength="40" placeholder="2 至 40 位字母、数字或 _ . @ -" /></el-form-item>
        <el-form-item label="初始密码" required><el-input v-model="form.password" type="password" autocomplete="new-password" show-password placeholder="至少 6 位，首次登录时须更改" /></el-form-item>
        <el-form-item label="昵称"><el-input v-model="form.nickname" maxlength="40" placeholder="选填，默认使用用户名" /></el-form-item>
      </template>
    </el-form>
    <small>以开发角色加入，可在「成员与小组」调整角色和分组。</small>
    <template #footer><el-button @click="visible=false">取消</el-button><el-button type="primary" :loading="saving" @click="add">{{ mode==='existing'?'加入项目':'注册并加入项目' }}</el-button></template>
  </el-dialog>
</template>
