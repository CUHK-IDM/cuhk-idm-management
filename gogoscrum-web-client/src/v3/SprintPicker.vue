<script setup>
import { computed } from 'vue'
import { ymd } from './display'
const props = defineProps({ sprints: { type: Array, default: () => [] }, modelValue: String, disabled: Boolean })
const emit = defineEmits(['update:modelValue'])
const selected = computed(() => props.sprints.find((s) => s.id === props.modelValue))
function period(s) {
  if (!s.start_date && !s.end_date) return '尚未安排日期'
  return (ymd(s.start_date) || '开始待定') + ' 至 ' + (ymd(s.end_date) || '结束待定')
}
</script>
<template>
  <el-select
    :model-value="modelValue"
    aria-label="所属迭代"
    placeholder="选择迭代"
    filterable
    :disabled="disabled"
    @update:model-value="(v) => emit('update:modelValue', v)">
    <el-option v-for="s in sprints" :key="s.id" :value="s.id" :label="s.name" class="dated-option">
      <div :title="s.name">{{ s.name }}</div>
      <small>{{ period(s) }}</small>
    </el-option>
  </el-select>
  <div class="period" v-if="selected">{{ period(selected) }}</div>
  <div class="period" v-else-if="!sprints.length">还没有迭代，请先到「迭代」新建</div>
</template>
<style scoped>
.dated-option.el-select-dropdown__item {
  height: auto;
  line-height: 20px;
  padding: 7px 20px;
}
.dated-option div {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: min(420px, 70vw);
}
.dated-option small,
.period {
  font-size: 12px;
  color: var(--el-text-color-regular);
  font-weight: 400;
  line-height: 1.6;
}
.period {
  margin-top: 4px;
}
</style>
