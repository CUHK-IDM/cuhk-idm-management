<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import ResourceBranch from './ResourceBranch.vue'
import Choice from './ResourceChoice.vue'
import { branchTree } from './resourceOptions'
const props = defineProps({ data: Object, edit: Boolean })
const emit = defineEmits(['update'])
const templates = {
  管理系统: [
    'HTTPS 入口｜域名与反向代理 → 静态页面｜成员端与管理端 → 前端构建产物',
    'HTTPS 入口｜域名与反向代理 → 应用 API → MySQL',
    'HTTPS 入口｜域名与反向代理 → 应用 API → Redis',
    'HTTPS 入口｜域名与反向代理 → 文件服务 → 上传目录'
  ],
  数据分析: ['业务数据源 → 采集与清洗 → 分析数据库 → 数据服务 → 可视化看板', '业务数据源 → 采集与清洗 → 归档存储'],
  视频服务: [
    '上传端 → 鉴权与上传 → 对象存储 → 转码 → 媒体库',
    '播放端 → CDN → 媒体库',
    '播放端 → 播放鉴权 API → 业务数据库'
  ],
  物联网: [
    '终端设备 → MQTT 网关 → 消息队列 → 消费服务 → 时序数据库',
    '监控面板 → 查询接口 → 时序数据库',
    '监控面板 → 控制服务 → MQTT 网关 → 终端设备'
  ],
  'GPU / AI 推理': [
    '客户端 → API 网关 → 推理服务 → GPU 节点',
    '客户端 → API 网关 → 检索服务 → 向量数据库',
    '知识文档 → 索引任务 → 向量数据库'
  ],
  其他: ['客户端 → 服务入口 → 业务应用 → 存储服务']
}
const current = ref('管理系统'),
  real = ref(false),
  dialog = ref(false),
  rows = ref([]),
  note = ref('')
const selected = computed(() => props.data.template || props.data.demand?.scene || props.data.scene || '管理系统')
watch(
  () => [props.data, props.data.deployedRoutes, selected.value],
  () => {
    current.value = Object.hasOwn(templates, selected.value) ? selected.value : '管理系统'
    real.value = !!props.data.deployedRoutes
  },
  { immediate: true }
)
function lines(s) {
  return s
    .split(/\r?\n/)
    .filter((x) => x.trim())
    .map((x) => x.split(/→|->/).map((v) => v.trim()))
}
const routes = computed(() => lines(real.value ? props.data.deployedRoutes : templates[current.value].join('\n')))
const tree = computed(() => branchTree(routes.value))
const choices = computed(() => [
  ...new Set([
    ...lines(props.data.deployedRoutes || '').flat(),
    ...rows.value.flat().filter(Boolean),
    ...props.data.cards
      .filter((c) => c.visible !== false)
      .flatMap((c) =>
        c.fields
          .filter((f) => f.shared !== false)
          .map((f) => f.actual || f.goal)
          .filter((x) => x && x.length <= 80 && !/→|->|[\r\n]/.test(x))
      ),
    ...props.data.services.map((x) => [x.name, x.version].filter(Boolean).join(' ')),
    ...Object.values(templates).flatMap((t) => lines(t.join('\n')).flat()),
    'OpenResty',
    'Nginx',
    'Spring Boot',
    '静态资源',
    '系统盘',
    '数据盘'
  ])
])
function open() {
  rows.value = lines(props.data.deployedRoutes || templates[current.value].join('\n'))
  note.value = props.data.proxy || ''
  dialog.value = true
}
function apply() {
  if (rows.value.some((r) => r.some((v) => !v || v.length > 80 || /→|->|[\r\n]/.test(v) || !v.split('｜')[0].trim())))
    return ElMessage.warning('请选择完整节点，节点名不超过 80 字且不能包含箭头')
  emit('update', {
    deployedRoutes: [...new Set(rows.value.map((r) => r.join(' → ')))].join('\n'),
    proxy: rows.value.length ? note.value : ''
  })
  dialog.value = false
}
</script>
<template>
  <div class="topology">
    <div class="line">
      <div class="actions">
        <el-radio-group v-if="data.deployedRoutes" v-model="real"
          ><el-radio-button :value="true">已部署架构</el-radio-button
          ><el-radio-button :value="false">推荐架构</el-radio-button></el-radio-group
        >
        <strong v-else>推荐架构</strong>
        <el-select v-if="!real" v-model="current" aria-label="项目类型" style="width: 165px"
          ><el-option v-for="(_, key) in templates" :key="key" :value="key"
        /></el-select>
      </div>
      <div class="actions" v-if="edit">
        <el-button v-if="!real && current !== selected" @click="emit('update', { template: current })"
          >设为项目模板</el-button
        >
        <el-button @click="open">{{ data.deployedRoutes ? '更新部署记录' : '登记实际部署' }}</el-button>
      </div>
    </div>
    <div class="canvas" :class="{ planned: !real }">
      <div class="line">
        <b>{{ real ? '已部署 · 静态记录' : current + ' · 推荐方案' }}</b
        ><small>{{ real ? '按部署时核对的配置展示' : '供部署前规划，未代表实际开通' }}</small>
      </div>
      <div class="treeArea"><ResourceBranch :items="tree" /></div>
      <p v-if="real && data.proxy" class="caption">{{ data.proxy }}</p>
    </div>
    <el-dialog
      v-model="dialog"
      title="登记实际部署"
      width="min(1050px,96vw)"
      top="6vh"
      append-to-body
      :close-on-click-modal="false">
      <div class="res routeForm">
        <p>从左向右选择节点，相同入口自动合并。可选择已有配置或补充“名称｜说明”。只记录可向成员公开的内容。</p>
        <div class="route" v-for="(r, i) in rows" :key="i">
          <div class="line">
            <b>路径 {{ i + 1 }}</b>
            <div class="actions">
              <el-button link :disabled="r.length >= 6" @click="r.push('')">增加节点</el-button>
              <el-button link :disabled="r.length <= 2" @click="r.pop()">去掉末项</el-button>
              <el-button link :disabled="rows.length >= 12" @click="rows.splice(i + 1, 0, [...r])">复制路径</el-button>
              <el-button link type="danger" @click="rows.splice(i, 1)">删除</el-button>
            </div>
          </div>
          <div class="actions">
            <Choice
              v-for="(_, j) in r"
              :key="j"
              v-model="r[j]"
              :options="choices"
              :limit="80"
              :label="'路径 ' + (i + 1) + ' 节点 ' + (j + 1)" />
          </div>
        </div>
        <el-button v-if="rows.length < 12" @click="rows.push(['', ''])">添加路径</el-button>
        <p v-if="!rows.length">确定后将清空实际部署记录，恢复推荐图。</p>
        <label v-else
          >部署说明<Choice
            v-model="note"
            :limit="1000"
            label="部署说明"
            :options="['前后端同域，网关按路径分流', '应用与数据库同机部署', '数据库独立部署', '静态文件由 CDN 分发']"
        /></label>
      </div>
      <template #footer
        ><el-button @click="dialog = false">取消</el-button
        ><el-button type="primary" @click="apply">确定</el-button></template
      >
    </el-dialog>
  </div>
</template>
<style scoped>
.canvas {
  --wire: #66aaa3;
  --pattern: solid;
  padding: 20px;
  border-radius: 14px;
  border: 1px solid var(--el-border-color-light);
  background: var(--el-fill-color-lighter);
  margin-top: 18px;
}
.canvas.planned {
  --pattern: dashed;
  --wire: #94a7b5;
}
.treeArea {
  overflow: auto;
  margin-top: 20px;
}
.caption {
  margin: 20px 0 0;
  padding: 13px 0 0;
  border-top: 1px solid var(--el-border-color);
  color: var(--el-text-color-regular);
}
.routeForm {
  max-height: 65vh;
  overflow: auto;
}
.route {
  margin-bottom: 12px;
  padding: 12px;
  background: var(--el-fill-color-light);
  border-radius: 8px;
}
.route .line,
.routeForm label {
  margin: 8px 0;
}
.route .resourceChoice {
  flex: 1 1 140px;
}
@media (max-width: 680px) {
  .canvas {
    padding: 12px;
  }
}
</style>
