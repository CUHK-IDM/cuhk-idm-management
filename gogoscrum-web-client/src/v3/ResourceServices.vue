<script setup>
import { ref } from 'vue'
import { serviceNames, modes } from './resources'
import { ElMessage } from 'element-plus'
import Choice from './ResourceChoice.vue'
import { versions } from './resourceOptions'
const props = defineProps({ items: Array, edit: Boolean, planning: Boolean })
const extra = ref('')
function toggle(name, enabled) {
  name = name.trim()
  if (!name) return
  const i = props.items.findIndex((s) => s.name === name)
  if (!enabled && i !== -1) props.items.splice(i, 1)
  if (enabled && i === -1)
    props.items.push({
      name,
      version: '',
      mode: ['Node.js', 'Vue', 'Vite', 'React', 'Element Plus', 'Maven'].includes(name) ? '仅构建' : '同机',
      mem: 1,
      cpu: 0.2,
      note: ''
    })
  if (enabled && i !== -1) ElMessage.info('已添加该服务')
  extra.value = ''
}
</script>
<template>
  <div v-if="edit" class="serviceChoices">
    <el-check-tag
      v-for="name in serviceNames"
      :key="name"
      :checked="items.some((s) => s.name === name)"
      @change="(v) => toggle(name, v)"
      >{{ name }}</el-check-tag
    >
    <Choice
      style="max-width: 200px"
      label="其他服务"
      :options="['Maven', 'Gradle', 'MinIO', 'RabbitMQ', 'MongoDB', 'Elasticsearch', 'Grafana', 'Kubernetes']"
      v-model="extra"
      placeholder="其他服务"
      :limit="50" /><el-button @click="toggle(extra, true)">添加</el-button>
  </div>
  <p v-if="edit" class="hint">
    选择技术后补充版本和用途，公示后成员可见。<span v-if="planning">仅同机服务计入主机负载。</span>
  </p>
  <div v-for="s in items" :key="s.name" class="serviceLine">
    <strong>{{ s.name }}</strong>
    <template v-if="edit">
      <label
        >部署方式<el-select v-model="s.mode"><el-option v-for="m in modes" :key="m" :value="m" /></el-select
      ></label>
      <label
        >版本<Choice
          label="版本"
          v-model="s.version"
          :limit="40"
          :options="versions[s.name] || ['1', '2', '3', '4', '5', '6', '7', '8']"
      /></label>
      <template v-if="planning && s.mode === '同机'"
        ><label
          >内存 GiB<Choice
            v-model="s.mem"
            numeric
            label="内存 GiB"
            :options="[0.1, 0.25, 0.5, 1, 2, 4, 8, 16, 32]" /></label
        ><label
          >峰值核数<Choice v-model="s.cpu" numeric label="峰值核数" :options="[0, 0.1, 0.2, 0.5, 1, 2, 4, 8]" /></label
      ></template>
      <label
        >用途与依赖<Choice
          v-model="s.note"
          label="用途与依赖"
          :limit="180"
          :options="[
            '成员端与管理端',
            '前端构建',
            '后端打包',
            '应用服务',
            '反向代理',
            '业务数据',
            '缓存',
            '运行环境',
            '文件存储',
            '容器编排',
            '自动化发布'
          ]"
      /></label>
      <el-button link type="danger" @click="toggle(s.name, false)">移除</el-button>
    </template>
    <template v-else
      ><span>{{ s.version }}</span
      ><span>{{ s.mode }}</span
      ><span>{{ s.note }}</span></template
    >
  </div>
  <p v-if="!edit && !items.length" class="hint">尚未登记技术服务</p>
</template>
<style scoped>
.serviceChoices,
.serviceLine {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.serviceLine {
  padding: 12px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.serviceLine strong {
  min-width: 100px;
}
.serviceLine label {
  flex: 1 1 100px;
}
.serviceLine label:last-of-type {
  flex: 2 1 155px;
}
</style>
