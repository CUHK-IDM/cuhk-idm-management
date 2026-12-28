<script setup>
// 新建 / 修改需求（5.2）。创建时只填基本信息和指派，设计在需求详情里由负责人编写。
import { ref, reactive, computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import dayjs from 'dayjs'
import Tinymce from '@/components/common/Tinymce.vue'
import SprintPicker from './SprintPicker.vue'
import PersonSelect from './PersonSelect.vue'
import Attach from './Attach.vue'
import { api, loadOptions, useMe, iso, changed, SOURCES, PRIORITY } from './core'
const props = defineProps({ modelValue: Boolean, req: Object, sprintId: String })
const emit = defineEmits(['update:modelValue', 'saved'])
const route = useRoute()
const p = route.params.projectId
const me = useMe()
const review = computed(() => props.req?.status === 'REVIEWING' || !!me.value.settings?.design_review_enabled)
const editing = computed(() => !!props.req)
const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const sprints = ref([])
const projectCode = ref('')
const saving = ref(false)
const blank = () => ({
  name: '',
  sprintId: '',
  ownerId: null,
  reviewerId: null,
  designDue: null,
  dueTime: null,
  priority: 'NORMAL',
  source: '项目需要',
  designPublic: false,
  description: '',
  files: []
})
const f = reactive(blank())
watch(
  () => props.modelValue,
  async (open) => {
    if (!open) return
    Object.assign(f, blank())
    const o = await loadOptions(p)
    sprints.value = o.sprints
    projectCode.value = o.projectCode
    const r = props.req
    if (r)
      Object.assign(f, {
        name: r.name,
        sprintId: r.backlog ? '' : r.sprint_id,
        ownerId: r.owner_id,
        reviewerId: r.reviewer_id,
        designDue: r.design_due ? new Date(r.design_due) : null,
        dueTime: r.due_time ? new Date(r.due_time) : null,
        priority: r.priority === 'TRIVIAL' ? 'LOW' : r.priority || 'NORMAL',
        source: r.source || '项目需要',
        designPublic: !!r.design_public,
        description: r.description || '',
        files: r.files || []
      })
    else {
      f.sprintId = props.sprintId || o.currentSprintId || ''
      f.reviewerId = me.value.userId
      f.designDue = dayjs().add(3, 'day').hour(18).minute(0).second(0).toDate()
    }
  }
)
const PRIORITIES = ['CRITICAL', 'MAJOR', 'NORMAL', 'LOW']
const selfReview = computed(() => f.ownerId && f.ownerId === f.reviewerId)
async function save() {
  saving.value = true
  const body = {
    name: f.name,
    sprintId: f.sprintId || null,
    ownerId: f.ownerId || null,
    reviewerId: review.value ? f.reviewerId : null,
    designDue: review.value ? iso(f.designDue) : null,
    dueTime: review.value ? iso(f.dueTime) : null,
    priority: f.priority,
    source: f.source,
    designPublic: f.designPublic,
    description: f.description,
    fileIds: f.files.map((x) => x.id)
  }
  try {
    const r = editing.value
      ? await api.put('/requirements/' + props.req.id, { ...body, revision: props.req.revision })
      : await api.post('/projects/' + p + '/requirements', body)
    changed()
    emit('saved', r)
    visible.value = false
  } catch {
    /* 已提示 */
  } finally {
    saving.value = false
  }
}
</script>
<template>
  <el-dialog v-model="visible" :title="editing ? '修改需求' : '新建需求'" width="720px" top="6vh" :close-on-click-modal="false" append-to-body>
    <el-form label-position="top" @submit.prevent>
      <el-form-item label="需求名称" required>
        <el-input v-model="f.name" maxlength="500" show-word-limit placeholder="用一句话说明要做什么，例如：订单列表支持按客户导出" />
        <div class="hint" v-if="!editing">需求编号由系统在创建后自动生成，格式为项目代号和流水号<span v-if="projectCode">，例如 {{ projectCode }}-12</span>。需求和任务共用流水号。</div>
      </el-form-item>
      <div class="two">
        <el-form-item label="所属迭代" required>
          <SprintPicker v-model="f.sprintId" :sprints="sprints" />
        </el-form-item>
        <el-form-item label="需求来源">
          <el-select v-model="f.source">
            <el-option v-for="s in SOURCES" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
        <el-form-item label="需求负责人" required>
          <PersonSelect v-model="f.ownerId" :roles="['PM', 'PRODUCT']" placeholder="谁来编写需求设计" />
          <div class="hint">{{ review ? '负责编写需求设计并提交评审' : '负责编写需求设计，提交后直接归档' }}</div>
        </el-form-item>
        <el-form-item v-if="review" label="评审人" required>
          <PersonSelect v-model="f.reviewerId" :roles="['PM', 'PRODUCT']" placeholder="谁来评审设计" />
          <div class="hint">{{ selfReview ? '负责人与评审人相同：提交设计时直接归档（自评审）' : '评审通过即视为需求验收，设计归档后可以拆解任务' }}</div>
        </el-form-item>
        <el-form-item v-if="review" label="设计截止" required>
          <el-date-picker v-model="f.designDue" type="datetime" format="YYYY-MM-DD HH:mm" placeholder="设计需在何时提交" style="width: 100%" />
        </el-form-item>
        <el-form-item v-if="review" label="需求截止">
          <el-date-picker v-model="f.dueTime" type="datetime" format="YYYY-MM-DD HH:mm" placeholder="选填，整个需求期望完成的时间" style="width: 100%" />
          <div class="hint">不能早于设计截止；拆解任务时作为参考</div>
        </el-form-item>
        <el-form-item label="优先级" class="wide">
          <el-radio-group v-model="f.priority">
            <el-radio-button v-for="k in PRIORITIES" :key="k" :value="k">{{ PRIORITY[k].name }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
      </div>
      <el-form-item label="需求描述">
        <Tinymce v-model="f.description" class="desc-editor" :height="260" text-only />
        <div class="hint">背景、目标用户和期望效果，只录入文字；截图、原型等文件请在下方「附件」上传，详细方案写在需求设计里。</div>
      </el-form-item>
      <el-form-item label="附件"><Attach v-model="f.files" /></el-form-item>
      <el-form-item label="设计对执行人员公开">
        <el-switch v-model="f.designPublic" />
        <span class="hint inline">开启后，任务负责人、协助人和测试人可在任务详情中查看归档的需求设计</span>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">{{ editing ? '保存修改' : '创建需求' }}</el-button>
    </template>
  </el-dialog>
</template>
<style scoped>
.two { display: grid; grid-template-columns: 1fr 1fr; gap: 0 18px; }
.two .wide { grid-column: 1 / -1; }
.two > * {min-width:0}
.two :deep(.el-select) { width: 100%; }
.desc-editor { width: 100%; }
.desc-editor :deep(.tox-tinymce) { width: 100% !important; border-radius: 6px; }
.hint { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; margin-top: 3px; }
.hint.inline { margin: 0 0 0 10px; }
@media (max-width: 760px) { .two { grid-template-columns: 1fr; } }
</style>
