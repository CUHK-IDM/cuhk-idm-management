<script setup>
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
const props = defineProps({
  modelValue: [String, Number],
  label: String,
  options: { type: Array, default: () => [] },
  numeric: Boolean,
  limit: { type: Number, default: 400 },
  placeholder: String
})
const emit = defineEmits(['update:modelValue'])
const choices = computed(() => [
  ...new Set([props.modelValue, ...props.options].filter((v) => v != null && v !== '').map(String))
])
function select(raw) {
  const value = String(raw ?? '').trim()
  if (value.length > props.limit) return ElMessage.warning('请限制在 ' + props.limit + ' 字以内')
  if (props.numeric && value && (!Number.isFinite(Number(value)) || Number(value) < 0))
    return ElMessage.warning('请选择非负数')
  emit('update:modelValue', props.numeric ? (value === '' ? null : Number(value)) : value)
}
</script>
<template>
  <el-select
    class="resourceChoice"
    :model-value="modelValue == null ? '' : String(modelValue)"
    :aria-label="label"
    :placeholder="placeholder || '选择或补充'"
    filterable
    clearable
    allow-create
    default-first-option
    :reserve-keyword="false"
    @change="select">
    <el-option v-for="x in choices" :key="x" :value="x" :label="x" />
  </el-select>
</template>
<style scoped>
.resourceChoice {
  min-width: 0;
  width: 100%;
}
</style>
