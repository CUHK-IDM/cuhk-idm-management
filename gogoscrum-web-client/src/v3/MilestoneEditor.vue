<script setup>
import { ref, onBeforeUnmount, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, useMe } from './core'
import MilestoneFiles from './MilestoneFiles.vue'
import MeetingPicker from './MeetingPicker.vue'
import MeetingDocuments from './MeetingDocuments.vue'
import { kinds } from './milestones'
const props = defineProps({ node: Object, root: String, sprints: Array, manager: Boolean, today: String })
const emit = defineEmits(['close', 'saved', 'manage'])
const n = props.node
const me = useMe()
const curator = computed(() => !!me.value.can.curateMilestones)
const notes = ref(n.notes || ''),
  files = ref([...(n.files || [])])
const name = ref(n.name || ''),
  kind = ref(n.kind),
  start = ref(n.start_day || null),
  end = ref(n.plan_day || null),
  actual = ref(n.actual_day || null),
  sprintId = ref(n.sprint_id || null)
const hidden = ref(Boolean(n.hidden))
const originals=ref([]), invalid=ref(false)
const meeting=computed(()=>!n.sprint && ['MEETING','TRAINING','REVIEW'].includes(kind.value))
const part = (obj) => new Blob([JSON.stringify(obj)], { type: 'application/json' })
async function manage(action) {
  const dirty =
    originals.value.length > 0 ||
    files.value.some((f) => f.file) ||
    files.value.length !== (n.files?.length || 0) ||
    summary.value !== (n.summary || '') ||
    demo.value !== (n.demo_url || '') ||
    hidden.value !== Boolean(n.hidden) ||
    start.value !== (n.start_day || null) ||
    end.value !== (n.plan_day || null) ||
    pictures.value.some((pic) => pic.file) ||
    pictures.value.length !== n.photos.length
  if (
    action !== 'remove' &&
    dirty &&
    !(await ElMessageBox.confirm('若已修改节点，请先保存。继续将放弃本次未保存的内容。', '切换到迭代管理', {
      confirmButtonText: '继续',
      cancelButtonText: '返回'
    }).then(
      () => true,
      () => false
    ))
  )
    return
  emit('manage', action)
}
const summary = ref(n.summary || ''),
  demo = ref(n.demo_url || ''),
  busy = ref(false)
const pictures = ref(n.photos.map((id) => ({ id, url: '/api' + props.root + '/photos/' + id })))
function add(event) {
  for (const file of event.target.files) {
    if (pictures.value.length >= 6) {
      ElMessage.warning('每个节点最多 6 张图片')
      break
    }
    if (!['image/jpeg', 'image/png'].includes(file.type) || file.size > 5242880) {
      ElMessage.warning('请选择不超过 5 MB 的 JPG 或 PNG 图片')
      continue
    }
    pictures.value.push({ file, url: URL.createObjectURL(file) })
  }
  event.target.value = ''
}
function release(pic) {
  if (pic.file) URL.revokeObjectURL(pic.url)
}
function remove(i) {
  release(pictures.value.splice(i, 1)[0])
}
onBeforeUnmount(() => pictures.value.forEach(release))
async function save() {
  if (demo.value.trim()) {
    try {
      const u = new URL(demo.value.trim())
      if (!['https:', 'http:'].includes(u.protocol) || u.username || u.password) throw Error()
    } catch {
      return ElMessage.warning('请输入完整的 HTTP 或 HTTPS 演示地址')
    }
  }
  if(invalid.value) return ElMessage.warning('请先核对会议原件')
  if(originals.value.length && (!meeting.value || hidden.value))
    return ElMessage.warning('请选择可展示的会议、培训或评审，或先移除待上传的原件')
  const uploads = [...originals.value, ...files.value.map(f=>f.file), ...pictures.value.map(f=>f.file)]
  if (uploads.reduce((size,file)=>size+(file?.size || 0),0) > 49*1024*1024)
    return ElMessage.warning('本次新增图片和文件合计超过 49 MB，请分次上传')
  const body = new FormData()
  for (const file of originals.value) body.append('originals',file)
  if (!n.sprint) {
    if (!name.value.trim() || !end.value) return ElMessage.warning('请填写事件名称和计划日期')
    const event = {
      name: name.value.trim(),
      eventType: kind.value,
      plannedDate: end.value,
      actualDate: actual.value || null,
      clearActual: !!n.actual_day && !actual.value,
      sprintId: sprintId.value || null,
      notes: notes.value.trim()
    }
    if (!curator.value) {
      const path = props.root.replace(/\/milestones$/, '/events')
      busy.value = true
      try {
        body.append('event',part(event))
        const result = originals.value.length
          ? await api.post(path+'/'+(n.id || 0)+'/with-originals',body)
          : n.id ? await api.put(path + '/' + n.id, event) : await api.post(path, event)
        ElMessage.success('事件已保存')
        emit('saved', n.id || result.id)
      } catch {
        /* HTTP 层提示错误，保留正在编辑的内容。 */
      } finally {
        busy.value = false
      }
      return
    }
    if (
      notes.value !== (n.notes || '') ||
      !n.id ||
      name.value !== n.name ||
      kind.value !== n.kind ||
      end.value !== n.plan_day ||
      actual.value !== (n.actual_day || null) ||
      sprintId.value !== (n.sprint_id || null)
    ) {
      body.append('event', part(event))
    }
  } else if (start.value !== (n.start_day || null) || end.value !== (n.plan_day || null)) {
    if (!start.value || !end.value || start.value > end.value) return ElMessage.warning('请核对计划起止日期')
    body.append('plan', part({ start: start.value, end: end.value }))
  }
  body.append(
    'keepFiles',
    files.value
      .filter((f) => f.id)
      .map((f) => f.id)
      .join(',')
  )
  for (const f of files.value) if (f.file) body.append('files', f.file)
  body.append('hidden', String(hidden.value))
  body.append('revision', String(n.revision || 0))
  body.append('summary', summary.value)
  body.append('demoUrl', demo.value)
  for (const pic of pictures.value) pic.id ? body.append('keep', pic.id) : body.append('images', pic.file)
  busy.value = true
  try {
    const { id } = await api.post(props.root + '/' + (n.sprint ? 'sprint' : 'event') + '/' + (n.id || 0), body)
    ElMessage.success(hidden.value ? '已从大事记撤下，保留原记录及排期' : '已保存到大事记')
    emit('saved', id)
  } catch {
    // HTTP 层已提示，保留图片和文字以便重试。
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-dialog
    :model-value="true"
    :title="n.id ? '编辑 · ' + n.name : '添加事件'"
    top="5vh"
    :show-close="!busy"
    :close-on-press-escape="!busy"
    width="min(700px,94vw)"
    append-to-body
    :close-on-click-modal="false"
    @close="emit('close')">
    <el-form
      style="max-height: 65vh; overflow: auto; padding: 0 10px 0 2px"
      label-position="top"
      :disabled="busy"
      @submit.prevent>
      <template v-if="!n.sprint">
        <div class="fields">
          <el-form-item label="事件名称" required
            ><el-input v-model="name" maxlength="100" placeholder="如 V1.1 上线"
          /></el-form-item>
          <el-form-item label="事件类型"
            ><el-select v-model="kind"
              ><el-option v-for="(label, k) in kinds" :key="k" :value="k" :label="label" /></el-select
          ></el-form-item>
          <el-form-item label="计划日期" required
            ><el-date-picker v-model="end" value-format="YYYY-MM-DD"
          /></el-form-item>
          <el-form-item label="实际发生日"
            ><el-date-picker v-model="actual" value-format="YYYY-MM-DD" placeholder="留空表示尚未完成"
          /></el-form-item>
        </div>
        <div class="quick">
          <el-button link type="primary" @click="actual = actual ? null : today">{{
            actual ? '撤销完成' : '标为今天完成'
          }}</el-button>
          <el-select v-model="sprintId" clearable placeholder="关联迭代（选填）"
            ><el-option v-for="s in sprints" :key="s.id" :value="s.id" :label="s.name"
          /></el-select>
        </div>
      </template>
      <div v-else-if="manager && !n.actual_day" class="fields">
        <el-form-item label="计划开始"><el-date-picker v-model="start" value-format="YYYY-MM-DD" /></el-form-item>
        <el-form-item label="计划结束"><el-date-picker v-model="end" value-format="YYYY-MM-DD" /></el-form-item>
      </div>
      <p v-else>
        计划 {{ n.start_day || '待定' }} — {{ n.plan_day || '待定' }}　{{
          n.actual_day ? '实际结束 ' + n.actual_day : '由项目经理维护计划'
        }}
      </p>
      <el-form-item v-if="!n.sprint" label="事件说明（选填）">
        <el-input
          v-model="notes"
          type="textarea"
          :autosize="{minRows: 3, maxRows: 12}"
          maxlength="2000"
          show-word-limit
          :placeholder="'确认事项　会议决定了什么\n暴露的问题　具体障碍与影响（选填）\n下一步安排　何时、由谁交付什么（选填）'" />
      </el-form-item>
      <div v-if="meeting || originals.length || invalid">
        <MeetingDocuments v-if="n.archive" :node="n" />
        <MeetingPicker :title="name || '新会议'" :disabled="busy" :files="originals" @change="originals=$event" @invalid="invalid=$event" />
        <div class="note">会议原件按日期和主题存入知识库「会议交流」。支持 PDF、Word 等，每次最多 20 份、共 45 MB。原件对知识库读者可见，包括有阅读权限的访客。</div>
      </div>
      <template v-if="curator">
        <el-form-item label="文字概览"
          ><el-input
            v-model="summary"
            type="textarea"
            :rows="3"
            maxlength="800"
            show-word-limit
            placeholder="这个节点完成了什么？有哪些值得记录的决定或成果？"
        /></el-form-item>
        <el-form-item label="节点图片">
          <div class="photos">
            <div v-for="(pic, i) in pictures" :key="pic.url" class="pic">
              <img :src="pic.url" :alt="'预览 ' + (i + 1)" />
              <button type="button" :disabled="busy" :aria-label="'移除图片 ' + (i + 1)" @click="remove(i)">×</button>
            </div>
            <label v-if="pictures.length < 6" class="add"
              >＋ 添加图片<input type="file" multiple accept="image/png,image/jpeg" :disabled="busy" @change="add"
            /></label>
          </div>
        </el-form-item>
        <div class="note">最多 6 张 JPG 或 PNG，每张不超过 5 MB。项目正式成员均可查看，请勿上传敏感信息。</div>
        <el-form-item :label="meeting ? '节点展示附件（仅在节点展示）' : '附件'"
          ><MilestoneFiles v-model:files="files" :root="root" editable :busy="busy"
        /></el-form-item>
        <div class="note">
          最多 3 个附件，每个不超过 5 MB。支持 PDF、JPG、PNG 及 UTF-8 编码的 TXT、MD。点击文件名预览。
        </div>
        <el-form-item label="演示地址（选填）"
          ><el-input v-model="demo" placeholder="https://" maxlength="1024" clearable
        /></el-form-item>
        <div v-if="n.id" class="visibility">
          <el-checkbox v-model="hidden">撤销展示</el-checkbox>
          <small>{{ n.sprint ? '仅从迭代大事记撤下。迭代排期和任务仍在甘特图、任务看板中显示。' : '仅从大事记撤下。项目总览仍保留事件排期。' }}图片和附件保留。{{ hidden ? '取消勾选并保存即可恢复。' : '' }}</small>
        </div>
      </template>
      <div v-else>
        <p v-if="n.summary">{{ n.summary }}</p>
        <MilestoneFiles :root="root" :files="n.files" />
        <small>节点概览、图片和附件由项目经理或项目助理维护。</small>
      </div>
    </el-form>
    <template #footer
      ><div class="foot">
        <div>
          <template v-if="manager && n.sprint && !n.actual_day">
            <el-button link @click="manage('plan')" :disabled="busy">管理计划</el-button>
            <el-button v-if="!n.start_day || n.start_day <= today" link @click="manage('close')" :disabled="busy"
              >结束迭代</el-button
            >
          </template>
          <el-button v-if="manager && n.id && !n.sprint" link type="danger" @click="manage('remove')" :disabled="busy"
            >删除事件</el-button
          >
        </div>
        <div>
          <el-button @click="emit('close')" :disabled="busy">取消</el-button
          ><el-button type="primary" :loading="busy" @click="save">{{
            !curator ? '保存事件' : hidden ? '保存并撤下' : n.hidden ? '恢复展示' : '保存展示'
          }}</el-button>
        </div>
      </div></template
    >
  </el-dialog>
</template>
<style scoped>
.fields {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 230px), 1fr));
  gap: 0 16px;
}
.fields :deep(.el-date-editor) {
  width: 100%;
}
.quick,
.foot,
.visibility {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
}
.quick {
  margin-bottom: 16px;
}
.quick .el-select {
  max-width: 65%;
}
.visibility {
  border-top: 1px solid #e4eaf0;
  color: #65758a;
  padding-top: 8px;
}
.photos {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.pic,
.add {
  width: 125px;
  height: 88px;
  position: relative;
  overflow: hidden;
  border-radius: 8px;
}
.pic img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.pic button {
  background: #121926db;
  position: absolute;
  right: 5px;
  top: 5px;
  border: 0;
  color: white;
  cursor: pointer;
  border-radius: 50%;
  font-size: 17px;
}
.add {
  cursor: pointer;
  border: 1px dashed var(--el-color-primary);
  display: grid;
  place-items: center;
  color: var(--el-color-primary);
}
.add input {
  position: absolute;
  inset: 0;
  width: 100%;
  opacity: 0;
  cursor: pointer;
}
.add:focus-within {
  outline: 2px solid currentColor;
}
.note {
  margin: -6px 0 18px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-secondary);
}
</style>
