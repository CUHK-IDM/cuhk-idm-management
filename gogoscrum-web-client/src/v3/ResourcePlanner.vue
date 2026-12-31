<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  images,
  regions,
  baseFields,
  optional,
  issues,
  calculate,
  ruleVersion,
  round,
  adopt,
  downloadCsv
} from './resources'
import ResourceServices from './ResourceServices.vue'
import Choice from './ResourceChoice.vue'
import { numbers, values } from './resourceOptions'
const props = defineProps({ data: Object })
const emit = defineEmits(['done'])
const d = computed(() => props.data.demand)
const zones = computed(() => regions.find((r) => r[0] === d.value.region)?.[2] || '')
function onArch() {
  if (!images(d.value.arch).includes(d.value.platform)) d.value.platform = images(d.value.arch)[0]
}
const errors = computed(() => issues(d.value, props.data.services))
const plans = computed(() => calculate(d.value, props.data.services))
const chosen = ref(1),
  details = computed(() => plans.value[chosen.value])
const groups = [
  ['video', 'download', 'upload', 'iot'],
  ['data', 'oss', 'backup'],
  ['domain', 'security', 'knowledge', 'ha']
]
const names = ['视频与传输', '数据与存储', '域名、安全与可用性']
const matching = ref(null)
const selected = ref({})
const resultBox = ref()
function showPlans() {
  resultBox.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}
const locked = computed(() =>
  props.data.cards.some((c) => (c.planKey || (c.type === '主机' && c.need !== '不需要')) && c.state !== '待采购')
)
const summary = (r) => r.spec.map(([k, v]) => k + ' ' + v).join(' · ')
function compare(plan) {
  matching.value = plan
  selected.value = Object.fromEntries(
    plan.rows.map((r) => [
      r.key,
      props.data.cards.find((c) => c.planKey === r.key)?.id ||
        props.data.cards.find(
          (c) => c.type === r.type && c.type !== '其他' && c.state === '待采购' && c.need !== '不需要'
        )?.id ||
        ''
    ])
  )
}
function confirm() {
  const ids = Object.values(selected.value).filter(Boolean)
  if (new Set(ids).size !== ids.length) return ElMessage.warning('每项建议需关联不同的资源')
  try {
    const next = JSON.parse(JSON.stringify(props.data))
    adopt(next, matching.value, selected.value)
    emit('done', next)
  } catch (e) {
    return ElMessage.warning(e.message)
  }
  matching.value = null
}
function exportPlan(x) {
  downloadCsv(x.name, [
    ['选型方案', '规则', '资源', '建议配置', '说明', '地域', '预算'],
    ...x.rows.map((r) => [
      x.name,
      ruleVersion,
      r.key,
      summary(r),
      [x.note, ...x.warnings, '价格和库存待核'].join('；'),
      x.region || '待确认',
      x.budget || '未填写'
    ])
  ])
}
</script>
<template>
  <div class="planner">
    <div class="line quick">
      <span>启用 {{ optional.filter(([k]) => d.on[k]).length }} 项配套 · {{ data.services.length }} 项环境服务</span>
      <el-button link type="primary" @click="showPlans">{{
        errors.length ? '待核对 ' + errors.length + ' 项' : '查看三档方案 ↓'
      }}</el-button>
    </div>
    <section class="box">
      <div class="line">
        <h3>01　业务与部署边界</h3>
        <span class="hint">地域、镜像参考阿里云 ECS，库存与年费需另核</span>
      </div>
      <div class="formGrid">
        <label
          >应用场景<el-select v-model="d.scene"
            ><el-option
              v-for="s in ['管理系统', '数据分析', '视频服务', '物联网', 'GPU / AI 推理', '其他']"
              :key="s"
              :value="s" /></el-select
        ></label>
        <label
          >地域<el-select
            v-model="d.region"
            filterable
            clearable
            placeholder="待确认"
            aria-label="地域"
            @change="d.zone = ''">
            <el-option
              v-for="[region, id] in regions"
              :key="id"
              :value="region"
              :label="region + ' · ' + id" /></el-select
        ></label>
        <label
          >可用区<el-select v-model="d.zone" :disabled="!zones" clearable placeholder="不限" aria-label="可用区"
            ><el-option v-for="z in zones" :key="z" :value="z" :label="'可用区 ' + z" /></el-select
        ></label>
        <label>预算（元/年）<Choice numeric v-model="d.yearly" label="年度预算" :options="numbers('yearly')" /></label>
        <label
          >架构<el-select v-model="d.arch" @change="onArch"
            ><el-option value="x86" /><el-option value="ARM" /></el-select
        ></label>
        <label
          >系统镜像<el-select aria-label="系统镜像" v-model="d.platform"
            ><el-option v-for="os in images(d.arch)" :key="os" :value="os" /></el-select
        ></label>
        <label>日活人数（规划参考）<Choice numeric v-model="d.dau" label="日活人数" :options="numbers('dau')" /></label>
        <label v-for="[label, k, init] of baseFields.slice(0, 3)" :key="k"
          >{{ label }}<Choice numeric v-model="d[k]" :label="label" :options="numbers(k, init)"
        /></label>
      </div>
      <details>
        <summary>高级参数 · 请求与常驻开销</summary>
        <div class="formGrid">
          <label v-for="[label, k, init] of baseFields.slice(3)" :key="k"
            >{{ label }}<Choice numeric v-model="d[k]" :label="label" :options="numbers(k, init)"
          /></label>
        </div>
      </details>
      <p class="hint">
        初值用于演算。基础内存和其他进程核数需扣除下方单列的同机服务，避免重复计算。无实测数据请先试配压测。
      </p>
    </section>
    <section class="box">
      <h3>02　按需选择服务</h3>
      <p class="hint">关闭后保留参数供再次填写，不参与本次估算。未启用视频和下载时只计算业务接口流量。</p>
      <div v-for="(group, i) in groups" :key="i" class="group">
        <h4>{{ names[i] }}</h4>
        <div class="switchGrid">
          <div
            v-for="[id, title, ...fields] in optional.filter((o) => group.includes(o[0]))"
            :key="id"
            :class="{ enabled: d.on[id] }"
            class="toggle">
            <div class="line">
              <strong>{{ title }}</strong
              ><el-switch :aria-label="title" v-model="d.on[id]" />
            </div>
            <div v-if="d.on[id]" class="formGrid">
              <label
                v-for="[label, k, val] of fields.filter((x) => x[1] !== 'hit' || d.path === 'CDN 回源主机')"
                :key="k"
                >{{ label }}
                <el-select
                  v-if="Array.isArray(val)"
                  :multiple="k === 'securityItems'"
                  v-model="d[k]"
                  :aria-label="label"
                  ><el-option v-for="opt in val" :value="opt" :key="opt"
                /></el-select>
                <Choice
                  numeric
                  v-else-if="typeof val === 'number'"
                  v-model="d[k]"
                  :label="label"
                  :options="numbers(k, val)" />
                <Choice
                  v-else
                  v-model="d[k]"
                  :label="label"
                  :options="values(k === 'domainName' ? '域名' : label, data.cards)"
                  :placeholder="k === 'domainName' ? '选择或补充域名' : '选择服务商'" />
              </label>
            </div>
          </div>
        </div>
      </div>
      <h4>基础环境与中间件</h4>
      <ResourceServices planning edit :items="data.services" />
    </section>
    <section ref="resultBox" class="box resultBox">
      <div class="line">
        <h3>03　比较采购方案</h3>
        <span class="hint">{{ ruleVersion }} · 阿里云 ECS 离线试配</span>
      </div>
      <el-alert v-if="errors.length" :title="errors.join('、')" :closable="false" type="warning" />
      <template v-else>
        <div class="plans" aria-live="polite">
          <button
            v-for="(x, i) in plans"
            :key="x.name"
            :class="{ picked: chosen === i }"
            :aria-pressed="chosen === i"
            @click="chosen = i">
            <b>{{ x.name }} {{ chosen === i ? '✓' : '' }}</b
            ><small>{{ x.note }}</small>
            <strong>{{ x.sku?.name || '需专项选型' }}</strong>
            <span>{{ x.count }} 台 × {{ x.sku?.cores || x.cpu }} 核 / {{ x.sku?.ram || x.ram }} GiB</span>
            <span>公网 {{ x.bw }} Mbps · 系统盘 {{ d.system }} GiB / 台</span>
            <span v-if="x.disk">数据盘 {{ x.disk }} GiB</span>
            <span v-if="x.oss">OSS {{ x.oss }} GiB</span>
            <small>CPU 目标 {{ round(x.limit * 100) }}% · 带宽余量 {{ round(x.extra * 100) }}%</small>
          </button>
        </div>
        <div class="line">
          <h4>{{ details.name }} · 匹配依据</h4>
          <div class="actions">
            <el-button @click="exportPlan(details)">导出选型清单</el-button
            ><el-button v-if="!locked" type="primary" :disabled="!details.sku" @click="compare(details)"
              >确认选型</el-button
            >
          </div>
        </div>
        <p v-if="locked" class="warn">已有资源采购中或已到位，本次仅可试算和导出，不能替换原采购方案。</p>
        <p>
          预计 {{ details.qps }} QPS，单请求 {{ d.cpu }} CPU 毫秒，其他峰值 {{ details.cpuBase }} 核。按
          {{ details.scale.toFixed(2) }} 倍业务量及 {{ round(details.free * 100) }}% 内存与存储预留，单台至少
          {{ details.cpu }} 核、{{ details.ram }} GiB。基础工作集 {{ details.memBase }} GiB。
        </p>
        <p>
          主机净出网　接口 {{ details.parts[0] }}<template v-if="d.on.download"> + 下载 {{ details.parts[1] }}</template
          ><template v-if="d.on.video"> + 视频 {{ details.parts[2] }}</template
          ><template v-if="d.on.iot"> + 消息 {{ details.parts[3] }}</template> Mbps。<template
            v-if="details.cold !== null"
            >全部回源上界 {{ details.cold }} Mbps。</template
          >
        </p>
        <p class="hint">
          从 c8i、g8i、r8i 的 large 至 2xlarge
          中选取同时满足核数和内存、相对富余最小的型号。多档可能同型。价格、库存、可用区、公网与磁盘性能请另核。
        </p>
        <p v-for="msg in details.warnings" :key="msg" class="warn">{{ msg }}</p>
        <div class="specRow" v-for="r in details.rows" :key="r.key">
          <strong>{{ r.key }}</strong
          ><span>{{ summary(r) }}</span>
        </div>
      </template>
      <details v-if="data.plans.length">
        <summary>已采纳方案记录 · {{ data.plans.length }}</summary>
        <div class="line" v-for="(s, i) in data.plans" :key="i">
          {{ s.date.slice(0, 10) }}　{{ s.plan.name }} · {{ s.plan.sku?.name || '待复核' }} ·
          {{ s.plan.bw }} Mbps<el-button link @click="exportPlan(s.plan)">导出</el-button>
        </div>
      </details>
    </section>
    <el-dialog
      :model-value="!!matching"
      @close="matching = null"
      title="确认选型并登记待采购资源"
      width="min(720px,95vw)"
      append-to-body>
      <p>确认后保存为待采购资源，成员可见的配置将自动更新。保留手动调整过的配置。</p>
      <div v-for="r in matching?.rows" :key="r.key" style="margin: 15px 0">
        <b>{{ r.key }}</b
        >　{{ summary(r) }}
        <el-select
          v-model="selected[r.key]"
          placeholder="新建资源卡片"
          :disabled="data.cards.some((c) => c.planKey === r.key)">
          <el-option label="新建资源卡片" value="" />
          <el-option
            v-for="c in data.cards.filter((c) => c.type === r.type && (!c.planKey || c.planKey === r.key))"
            :value="c.id"
            :key="c.id"
            :label="c.name + ' · ' + c.state" />
        </el-select>
        <div v-if="selected[r.key]">
          已登记　{{
            data.cards
              .find((c) => c.id === selected[r.key])
              ?.fields.filter((f) => f.actual)
              .map((f) => f.label + ' ' + f.actual)
              .join(' · ') || '待登记'
          }}
        </div>
      </div>
      <template #footer
        ><el-button @click="matching = null">取消</el-button
        ><el-button type="primary" @click="confirm">确认并保存为待采购</el-button></template
      >
    </el-dialog>
  </div>
</template>
<style scoped>
.planner {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
}
.quick {
  position: sticky;
  top: 0;
  z-index: 5;
  background: var(--el-bg-color);
  padding: 8px 4px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  color: var(--el-text-color-regular);
}
.resultBox {
  scroll-margin-top: 75px;
}
.group {
  margin-bottom: 16px;
}
.switchGrid,
.plans {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(215px, 100%), 1fr));
  gap: 12px;
  align-items: start;
}
.toggle,
.plans button {
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
  background: var(--el-bg-color);
  padding: 10px 14px;
}
.toggle.enabled {
  grid-column: 1/-1;
  background: var(--el-fill-color-lighter);
}
.plans {
  margin: 20px 0;
  align-items: stretch;
}
.plans button {
  cursor: pointer;
  text-align: left;
  color: inherit;
  line-height: 1.8;
  display: grid;
  font-size: 14px;
  gap: 4px;
}
.plans b {
  font-size: 16px;
}
.plans strong {
  font-size: 19px;
  margin: 6px 0;
  color: var(--el-color-primary);
}
.plans button.picked {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  box-shadow: inset 0 0 0 1px var(--el-color-primary);
}
.plans small {
  color: var(--el-text-color-regular);
  font-size: 12px;
}
</style>
