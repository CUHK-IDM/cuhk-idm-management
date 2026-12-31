<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { technologyKey } from './resources'

const props = defineProps({
  items: { type: Array, default: () => [] },
  categories: { type: Object, required: true },
  manage: Boolean,
  existing: Set
})
const emit = defineEmits(['update:items'])
const platforms = ['Web应用', '本地应用']
const chosen = ref(''), category = ref(''), search = ref('')
const count = (p) => props.items.filter(t => t.platform === p).length
const platform = computed(() => chosen.value || platforms.find(count) || platforms[0])
watch(platform, () => { category.value=''; search.value='' })
const local = computed(() => platform.value === platforms[1])
const groups = computed(() => (props.categories[platform.value] || []).map(name => ({
  name,
  rows: props.items.filter(t => t.platform===platform.value && t.category===name &&
    (!search.value.trim() || Object.values(t).join(' ').toLowerCase().includes(search.value.trim().toLowerCase())))
})).filter(g => g.rows.length))
const visible = computed(() => groups.value.filter(g => !category.value || category.value===g.name))
const current = ref(null), original = ref(null)
function open(row) {
  original.value = row
  current.value = row ? {...row} : {platform:platform.value,category:category.value || props.categories[platform.value][0]}
}
function changePlatform(p) {
  current.value.category = props.categories[p][0]
  for(const field of ['web','windows','mac']) delete current.value[field]
}
function save() {
  const t = Object.fromEntries(Object.entries(current.value).filter(([,x]) => x?.trim()).map(([k,x]) => [k,x.trim()]))
  if(!t.module || !(t.web || t.windows || t.mac)) return ElMessage.warning('请填写技术模块和对应平台的选型')
  if (props.items.some(x => x!==original.value && technologyKey(x)===technologyKey(t)))
    return ElMessage.warning('当前分类中已有同名模块，请编辑原记录')
  if(t.url && !/^https?:\/\/[^\s?#@]+$/i.test(t.url)) return ElMessage.warning('请输入不含参数和凭据的 HTTP 或 HTTPS 链接')
  emit('update:items',original.value ? props.items.map(x=>x===original.value?t:x) : [...props.items,t])
  chosen.value=t.platform
  category.value=''
  search.value=''
  current.value=null
}
async function remove(t) {
  if(await ElMessageBox.confirm('从编辑区移除「'+t.module+'」？','移除模块',{type:'warning'}).then(()=>true,()=>false))
    emit('update:items',props.items.filter(x=>x!==t))
}
</script>

<template>
  <section class="catalog">
    <div class="filters">
      <div class="platforms">
        <button v-for="p in platforms" :key="p" type="button" :aria-pressed="platform===p" @click="chosen=p">
          {{ p==='Web应用'?'Web 应用':p }} <span>{{ count(p) }}</span>
        </button>
      </div>
      <el-select v-model="category" aria-label="筛选技术分类" clearable placeholder="全部分类" style="width:155px">
        <el-option v-for="c in categories[platform]" :key="c" :value="c" :label="c" />
      </el-select>
      <el-input v-model="search" clearable prefix-icon="Search" placeholder="搜索模块或技术" aria-label="搜索模块或技术" style="width:195px" />
      <el-button v-if="manage" type="primary" icon="Plus" @click="open(null)">新增模块</el-button>
    </div>
    <div v-if="visible.length" class="grid">
      <div class="techrow headings" :class="{local}">
        <span>技术模块</span>
        <template v-if="local"><span>Windows</span><span>macOS</span></template>
        <span v-else>Web 应用技术选型</span>
        <span>实施要点与适用条件</span><span>参考文档</span>
      </div>
      <template v-for="group in visible" :key="group.name">
        <h4>{{ group.name }} <small>{{ group.rows.length }} 项</small></h4>
        <article class="techrow" :class="{local}" v-for="t in group.rows" :key="technologyKey(t)">
          <div>
            <strong>{{ t.module }}</strong>
            <small v-if="existing" class="mark">{{ existing.has(technologyKey(t)) ? '更新' : '新增' }}</small>
            <div v-if="manage" class="ops">
              <el-button link type="primary" @click="open(t)">编辑</el-button>
              <el-button link type="danger" @click="remove(t)">移除</el-button>
            </div>
          </div>
          <template v-if="local">
            <div data-title="Windows">{{ t.windows || '—' }}</div>
            <div data-title="macOS">{{ t.mac || '—' }}</div>
          </template>
          <div v-else data-title="Web">{{ t.web }}</div>
          <div data-title="实施要点" class="memo">{{ t.note || '—' }}</div>
          <div data-title="参考文档">
            <a v-if="t.url && /^https?:\/\//i.test(t.url)" :href="t.url" target="_blank" rel="noopener noreferrer">{{ t.reference || '打开文档' }} ↗</a>
            <template v-else>{{ t.reference || '—' }}</template>
          </div>
        </article>
      </template>
    </div>
    <p v-else class="empty">{{ !count(platform) ? '该应用尚未登记技术选型' : '当前筛选条件下暂无模块' }}</p>
    <el-dialog v-if="current" :model-value="true" append-to-body width="min(590px,94vw)"
      :title="original?'编辑技术模块':'新增技术模块'" @close="current=null" :close-on-click-modal="false">
      <el-form label-position="top" class="techfields" @submit.prevent="save">
        <el-form-item label="应用端">
          <el-select v-model="current.platform" @change="changePlatform">
            <el-option v-for="p in platforms" :key="p" :value="p" :label="p" />
          </el-select>
        </el-form-item>
        <el-form-item label="技术分类">
          <el-select v-model="current.category" filterable>
            <el-option v-for="c in categories[current.platform]" :key="c" :value="c" :label="c" />
          </el-select>
        </el-form-item>
        <el-form-item label="技术模块" class="wide" required><el-input v-model="current.module" maxlength="100" placeholder="例如 前端框架" /></el-form-item>
        <el-form-item v-if="current.platform==='Web应用'" class="wide" label="Web 应用技术选型" required><el-input v-model="current.web" type="textarea" maxlength="5000" /></el-form-item>
        <template v-else>
          <el-form-item label="Windows"><el-input v-model="current.windows" type="textarea" maxlength="5000" placeholder="至少填写一个系统" /></el-form-item>
          <el-form-item label="macOS"><el-input v-model="current.mac" type="textarea" maxlength="5000" placeholder="至少填写一个系统" /></el-form-item>
        </template>
        <el-form-item class="wide" label="实施要点与适用条件"><el-input type="textarea" v-model="current.note" maxlength="5000" :rows="3" /></el-form-item>
        <el-form-item label="参考文档"><el-input v-model="current.reference" placeholder="文档名称" maxlength="5000" /></el-form-item>
        <el-form-item label="参考链接"><el-input v-model="current.url" placeholder="https://" maxlength="2048" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="current=null">取消</el-button><el-button type="primary" @click="save">确定</el-button></template>
    </el-dialog>
  </section>
</template>

<style scoped>
.catalog { min-width:0; margin:12px 0 20px; }
.filters,.platforms,.ops {display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.filters {margin-bottom:14px}
.platforms {gap:2px;padding:3px;background:var(--el-fill-color-light);border-radius:8px;margin-right:auto}
.platforms button {font:inherit;border:0;border-radius:6px;padding:7px 12px;cursor:pointer;color:var(--el-text-color-regular);background:none}
.platforms button[aria-pressed=true] {color:var(--el-color-primary-dark-2);background:var(--el-bg-color);box-shadow:0 1px 4px #0001;font-weight:600}
.platforms span,h4 small {margin-left:5px;font-variant-numeric:tabular-nums;font-size:12px;font-weight:400}
.grid {border:1px solid var(--el-border-color-lighter);border-radius:10px;overflow:hidden}
.techrow {display:grid;grid-template-columns:1.15fr 1.65fr 2.7fr 1fr;gap:18px;padding:14px 16px;line-height:1.65;white-space:pre-line;overflow-wrap:anywhere;font-size:13px}
.techrow.local {grid-template-columns:1.15fr 1.4fr 1.4fr 2.5fr 1fr}
.techrow>* {min-width:0}
.techrow+.techrow {border-top:1px solid var(--el-border-color-lighter)}
.headings {background:var(--el-fill-color-light);padding-block:10px;font-weight:600}
h4 {margin:0;padding:10px 16px;background:var(--el-color-primary-light-9);color:var(--el-color-primary-dark-2);font-size:14px}
.memo,.empty {color:var(--el-text-color-regular)}
.mark,a {color:var(--el-color-primary-dark-2)}
.mark {margin-left:6px}
.ops {margin-top:6px;gap:0}
.techfields {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 14px}
.wide {grid-column:1/-1}
@media(max-width:800px){
  .techrow,.techrow.local,.techfields {grid-template-columns:minmax(0,1fr);gap:6px}
  .headings {display:none}
  [data-title]::before {content:attr(data-title);color:var(--el-text-color-secondary);margin-right:8px}
}
</style>
