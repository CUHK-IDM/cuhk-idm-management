<script setup>
// 成员下拉：按角色过滤（开启按角色限制时），显示角色。
import { computed } from 'vue'
import { usePeople, useMe, ROLE } from './core'
const props = defineProps({
  modelValue: [String, Number, Array],
  roles: { type: Array, default: () => [] },
  selfTesters: { type: Array, default: () => [] },
  multiple: Boolean,
  exclude: { type: Array, default: () => [] },
  placeholder: { type: String, default: '请选择成员' },
  clearable: Boolean,
  extra: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'change'])
const people = usePeople()
const me = useMe()
const list = computed(() =>
  people.value.filter(
    (x) =>
      !x.roles.includes('GUEST') &&
      !props.exclude.map(String).includes(x.user_id) &&
      (!me.value.restricted || !props.roles.length || (x.roles.includes('DEV') && props.selfTesters.includes(x.user_id)) || x.roles.some((r) => props.roles.includes(r)))
  )
)
const value = computed({
  get: () => (props.multiple ? (props.modelValue || []).map(String) : props.modelValue == null ? '' : String(props.modelValue)),
  set: (v) => {
    emit('update:modelValue', v === '' ? null : v)
    emit('change', v)
  }
})
</script>
<template>
  <el-select v-model="value" :multiple="multiple" filterable :clearable="clearable" :placeholder="placeholder" style="width: 100%">
    <el-option v-for="o in extra" :key="o.value" :label="o.label" :value="o.value" />
    <el-option v-for="x in list" :key="x.user_id" :label="x.nickname" :value="x.user_id">
      <span>{{ x.nickname }}</span>
      <span class="role">{{ props.selfTesters.includes(x.user_id) ? '自测 · ' : '' }}{{ x.roles.filter(r => me.menus.includes('cases') || r!=='TEST').map((r) => ROLE[r]).join('、') || '成员' }}</span>
    </el-option>
  </el-select>
</template>
<style scoped>
.role { float: right; color: var(--el-text-color-secondary); font-size: 12px; margin-left: 16px; }
</style>
