<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { get, projectPath } from './shared'
defineProps({ plan: Object, project: Object })
const releases = ref([]),
  p = useRoute().params.projectId
onMounted(async () => (releases.value = (await get(projectPath(p) + '/releases')).data))
</script>
<template>
  <el-form-item label="关联迭代"
    ><el-select clearable v-model="plan.sprintId"
      ><el-option
        v-for="s in project.sprints?.filter((x) => !x.backlog)"
        :key="s.id"
        :value="s.id"
        :label="s.name" /></el-select
  ></el-form-item>
  <el-form-item label="目标版本"
    ><el-select clearable v-model="plan.releaseId"
      ><el-option v-for="v in releases" :key="v.id" :value="v.id" :label="v.version_no" /></el-select
  ></el-form-item>
</template>
