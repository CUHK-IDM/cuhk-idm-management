<script setup>
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import { makeCard, kinds, field } from './resources'
import Choice from './ResourceChoice.vue'
import { names, values, labels } from './resourceOptions'
const props = defineProps({ item: Object, cards: Array, initialType: String })
const emit = defineEmits(['apply', 'close'])
const input = ref(),
  extra = ref(''),
  more = ref(false)
const common = {
  主机: ['云厂商', '实例规格', 'vCPU', '内存 GiB', '系统盘 GiB', '操作系统'],
  公网: ['出网 Mbps'],
  数据盘: ['容量 GiB', '磁盘类型', '挂载用途'],
  域名: ['域名', '协议', '成员端', '管理端', 'HTTPS']
}
function init(card) {
  input.value = JSON.parse(JSON.stringify(card))
  for (const f of input.value.fields) {
    f.value = f.actual || f.goal || ''
    if (!props.item) f.shared = true
  }
}
init(props.item || makeCard(props.initialType))
const main = computed(() =>
  input.value.fields.filter(
    (f) => f.value || f.added || !common[input.value.type] || common[input.value.type].includes(f.label)
  )
)
const displayed = ref([...main.value])
function changeType(type) {
  const state = input.value.state
  init({ ...makeCard(type), state })
  displayed.value = [...main.value]
}
function add() {
  const key = extra.value.trim()
  if (!key || input.value.fields.some((f) => f.label === key)) return ElMessage.warning('请填写不重复的配置项')
  input.value.fields.push({ ...field(key), value: '', added: true })
  extra.value = ''
}
function commit() {
  const c = input.value
  if (!c.name.trim()) return ElMessage.warning('请填写资源名称')
  if (['服务器公网 IP', '项目访问地址'].includes(c.type) && c.state === '已到位' &&
      !c.fields.some(f => [c.type, '管理后台地址'].includes(f.label) && String(f.value || '').trim()))
    return ElMessage.warning('请填写' + c.type)
  for (const f of c.fields) {
    const v = String(f.value ?? '').trim()
    if (!v) {
      f.goal = ''
      f.actual = ''
    }
    if (c.state === '已到位') f.actual = v
    else {
      f.goal = v
      f.actual = ''
    }
    delete f.value
    delete f.added
  }
  c.touched = true
  emit('apply', c)
}
</script>
<template>
  <el-dialog
    :model-value="true"
    :title="item ? '编辑资源' : '登记资源'"
    width="min(650px,95vw)"
    top="7vh"
    :close-on-click-modal="false"
    @close="emit('close')">
    <div class="res simpleEdit">
      <div class="pair">
        <label v-if="!item"
          >资源类别<el-select aria-label="资源类别" :model-value="input.type" @change="changeType"
            ><el-option v-for="(_, name) in kinds" :key="name" :value="name" /></el-select
        ></label>
        <label
          >资源名称<Choice
            label="资源名称"
            v-model="input.name"
            :limit="80"
            :options="[
              input.type,
              ...(names[input.type] || []),
              ...cards.filter((c) => c.type === input.type).map((c) => c.name)
            ]"
        /></label>
      </div>
      <div class="line state">
        <b>到位状态</b
        ><el-select style="width: 145px" aria-label="到位状态" v-model="input.state"
          ><el-option v-for="s in ['待采购', '采购中', '已到位']" :key="s" :value="s"
        /></el-select>
      </div>
      <p v-if="input.type === '项目访问地址'" class="hint">填写完整的 HTTP 或 HTTPS 入口。使用个人账号或申请权限，请勿填写密码、令牌或带签名的链接。</p>
      <p v-if="input.type === '服务器公网 IP'" class="hint">只填写 IPv4 或 IPv6 地址，无需端口。默认仅管理者可见。</p>
      <div class="pair">
        <label v-for="f in more ? input.fields : displayed" :key="f.label"
          >{{ f.label }} {{ f.unit }}
          <el-date-picker
            v-if="/日期|到期日/.test(f.label)"
            v-model="f.value"
            value-format="YYYY-MM-DD"
            :editable="false"
            :aria-label="f.label" /><Choice v-else v-model="f.value" :label="f.label" :options="values(f.label, cards)"
              :placeholder="f.label === '服务器公网 IP' ? '输入公网 IP 后回车' : ['项目访问地址','管理后台地址'].includes(f.label) ? '输入 https:// 地址后回车' : ''"
        /></label>
      </div>
      <div class="line">
        <el-checkbox v-model="input.visible">向成员展示</el-checkbox>
        <el-button link type="primary" @click="more = !more">{{ more ? '收起' : '更多配置与可见范围' }}</el-button>
      </div>
      <template v-if="more">
        <div class="actions">
          <Choice
            v-model="extra"
            style="flex: 1"
            label="补充配置项"
            placeholder="选择补充配置项"
            :limit="35"
            :options="labels.filter((l) => !input.fields.some((f) => f.label === l))" /><el-button @click="add"
            >添加</el-button
          >
        </div>
        <label
          >说明<Choice
            v-model="input.summary"
            label="说明"
            :limit="500"
            :options="['与其他项目共享', '本项目独享', '按实际部署登记', '按选型方案预估']"
        /></label>
        <div v-if="input.visible">
          <small>保存后成员可见的配置（自定义项默认隐藏）</small>
          <div>
            <el-checkbox v-for="f in input.fields" :key="f.label" v-model="f.shared">{{ f.label }}</el-checkbox>
          </div>
        </div>
      </template>
      <small>从列表选择，缺少的值可搜索后按回车补充。留空不展示。请勿录入凭据或内部访问地址。</small>
    </div>
    <template #footer
      ><el-button @click="emit('close')">取消</el-button
      ><el-button type="primary" @click="commit">确定</el-button></template
    >
  </el-dialog>
</template>
<style scoped>
.simpleEdit {
  max-height: 64vh;
  overflow: auto;
  padding: 0 8px 0 2px;
}
.pair {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(225px, 100%), 1fr));
  gap: 12px 18px;
  margin: 8px 0;
}
.state {
  margin: 18px 0;
  padding: 12px;
  background: var(--el-fill-color-light);
  border-radius: 8px;
}
.simpleEdit small {
  display: block;
  margin-top: 8px;
}
</style>
