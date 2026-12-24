<script setup>
// 单条测试用例的编辑表单（7.2）。v-model 为 {name, precondition, steps[], expected, importance}。
const props = defineProps({ modelValue: { type: Object, required: true }, index: Number })
const c = props.modelValue
if (!c.steps || !c.steps.length) c.steps = ['']
if (!c.importance) c.importance = 'NORMAL'
const addStep = () => c.steps.push('')
const removeStep = (i) => c.steps.length > 1 && c.steps.splice(i, 1)
</script>
<template>
  <div class="v3-case-edit">
    <el-form-item label="用例名称" required>
      <el-input v-model="c.name" maxlength="255" placeholder="例如：按状态筛选后导出" />
    </el-form-item>
    <el-form-item label="前置条件">
      <el-input v-model="c.precondition" type="textarea" :rows="2" maxlength="5000" placeholder="例如：已登录，有至少 3 条已支付订单" />
    </el-form-item>
    <el-form-item label="测试步骤" required>
      <div class="steps">
        <div v-for="(s, i) in c.steps" :key="i" class="step">
          <span class="no">{{ i + 1 }}.</span>
          <el-input v-model="c.steps[i]" maxlength="1000" :placeholder="i === 0 ? '例如：在订单列表选择状态「已支付」' : '下一步操作'" :aria-label="'第 ' + (i + 1) + ' 步'" />
          <el-button link :disabled="c.steps.length === 1" :aria-label="'删除第 ' + (i + 1) + ' 步'" @click="removeStep(i)"><el-icon><Delete /></el-icon></el-button>
        </div>
        <el-button link type="primary" icon="Plus" @click="addStep">添加步骤</el-button>
      </div>
    </el-form-item>
    <el-form-item label="预期结果" required>
      <el-input v-model="c.expected" type="textarea" :rows="2" maxlength="5000" placeholder="例如：导出的文件只包含已支付订单" />
    </el-form-item>
    <el-form-item label="重要程度" required>
      <el-radio-group v-model="c.importance">
        <el-radio value="CORE">核心（版本回归时执行）</el-radio>
        <el-radio value="NORMAL">一般</el-radio>
      </el-radio-group>
    </el-form-item>
  </div>
</template>
<style scoped>
.steps { width: 100%; }
.step { display: flex; align-items: center; gap: 6px; margin-bottom: 6px; }
.no { width: 22px; color: var(--el-text-color-secondary); text-align: right; flex: none; }
</style>
