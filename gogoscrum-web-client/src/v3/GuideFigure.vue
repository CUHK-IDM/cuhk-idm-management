<script setup>
import { ref, watch, computed } from 'vue'
const props = defineProps({ topic: Object })
defineEmits(['jump'])
const active = ref(0)
watch(
  () => props.topic.id,
  () => (active.value = 0)
)
const action = computed(() => /新建|新增|发起|添加/.test(props.topic.map?.[0][0]))
const examples = {
  requirements: ['编号', '需求', '状态', '负责人'],
  tasks: ['编号', '任务', '状态', '负责人'],
  cases: ['用例', '重要程度', '所属任务', '最近结果'],
  outputs: ['时间', '完成人', '成果内容', '关联任务'],
  knowledge: ['名称', '类型', '操作'],
  discussions: ['话题', '分类', '回复']
}
</script>
<template>
  <figure v-if="topic.flow?.length" class="flow">
    <figcaption>{{ topic.id === 'terms' ? '概念关系图' : '流程图' }} <small>点击环节查看对应章节</small></figcaption>
    <div class="chain">
      <template v-for="([label, sub, id], i) in topic.flow" :key="label">
        <svg v-if="i" width="18" height="18" viewBox="0 0 20 20" aria-hidden="true">
          <path d="M1 10 H17 M11 4 L17 10 L11 16" fill="none" stroke="#479c90" stroke-width="1.8" />
        </svg>
        <button @click="$emit('jump', id)">
          <b>{{ label }}</b
          ><small>{{ sub }}</small>
        </button>
      </template>
    </div>
    <div v-for="[from, target, id] in topic.backs" :key="from" class="back">
      <button @click="$emit('jump', id)">
        <b>↶　{{ from }}</b
        ><span>{{ target }} →</span>
      </button>
    </div>
  </figure>
  <figure v-else-if="topic.map" class="example">
    <figcaption>页面示意图 <small>选择编号查看对应位置</small></figcaption>
    <div class="split">
      <div class="screen">
        <div class="side"><i /><i /><i /><i /><i /></div>
        <div class="module">
          <div class="top">
            <strong>{{ topic.title }}</strong
            ><span v-if="action" class="cta">{{ topic.map[0][0] }}</span
            ><span v-else-if="topic.id === 'overview'">选择迭代 ▾</span>
          </div>
          <div v-if="['overview', 'my'].includes(topic.id)" class="tiles"><i /><i /><i /><i /></div>
          <div v-if="topic.id === 'sprints'" class="strip">当前迭代　 ▰▰▰▱▱</div>
          <div v-else-if="topic.id === 'my'" class="days">未来两周<i v-for="d in 7" :key="d" /></div>
          <div v-else-if="!['overview', 'settings'].includes(topic.id)" class="tools">
            <span>{{ topic.map[1][0] }}　⌄</span><i /><i />
          </div>
          <div v-if="topic.id === 'sprints'" class="trail"><i /><i /><i /></div>
          <div v-else-if="topic.id === 'board'" class="lanes"><i /><i /><i /><i /><i /></div>
          <div v-else-if="topic.id === 'overview'" class="gantt"><i /><i /><i /></div>
          <div v-else-if="topic.id === 'settings'" class="sheet">
            <span>项目信息　成员与小组</span><i /><i /><span>代码仓库</span>
          </div>
          <div v-else class="list">
            <div>
              <span v-for="col in examples[topic.id] || ['我的任务', '状态']" :key="col">{{ col }}</span>
            </div>
            <div v-for="r in 2" :key="r"><i /><i /><i /></div>
          </div>
        </div>
        <button
          v-for="([name], i) in topic.map"
          :key="i"
          class="pin"
          :class="{ on: active === i }"
          :aria-label="name + ' 图例'"
          :style="{
            left: [action || topic.id === 'overview' ? '65%' : '45%', '42%', '70%'][i],
            top: [topic.id === 'my' ? '25%' : '13%', '39%', '74%'][i]
          }"
          @click="active = i">
          {{ i + 1 }}
        </button>
      </div>
      <div class="legend">
        <button v-for="([name, , note], i) in topic.map" :key="i" :class="{ on: active === i }" @click="active = i">
          <b>{{ i + 1 }}　{{ name }}</b
          ><small>{{ note }}</small>
        </button>
      </div>
    </div>
  </figure>
</template>
<style scoped>
figure {
  margin: 20px 0;
  padding: 16px;
  border: 1px solid #dfe9eb;
  border-radius: 14px;
  background: #f8fbfc;
  container-type: inline-size;
}
figcaption {
  font-size: 14px;
  font-weight: 650;
  margin-bottom: 14px;
}
figcaption small {
  font-weight: 400;
  margin-left: 10px;
  color: #687e89;
}
button {
  font: inherit;
  color: inherit;
  cursor: pointer;
  background: transparent;
  border: 0;
}
.chain {
  display: flex;
  align-items: center;
  gap: 4px;
}
.chain button {
  flex: 1;
  align-self: stretch;
  min-width: 0;
  padding: 12px 2px;
  border: 1px solid #c3e4df;
  background: white;
  border-radius: 9px;
  color: #12695f;
  font-size: 14px;
  line-height: 1.6;
}
.chain button:hover,
.chain button:first-child {
  background: #e3f6f1;
}
.chain svg {
  flex: none;
}
small {
  font-size: 12px;
}
button small {
  display: block;
  color: #58717d;
  margin-top: 4px;
}
.back {
  margin-top: 9px;
}
.back button {
  width: 100%;
  display: flex;
  justify-content: center;
  gap: 14px;
  font-size: 13px;
  color: #9b551c;
  border: 1px dashed #f0cfab;
  background: #fff8ee;
  border-radius: 7px;
  padding: 8px;
}
.back button:hover span {
  text-decoration: underline;
}
.split {
  display: grid;
  grid-template-columns: 1.3fr 1fr;
  gap: 14px;
  align-items: center;
}
.screen {
  display: flex;
  position: relative;
  border: 1px solid #dce4e9;
  border-top: 11px solid #e3ebef;
  border-radius: 9px;
  background: white;
  font-size: 11px;
  color: #5b6d7c;
  min-height: 168px;
  overflow: hidden;
}
.side {
  width: 17%;
  padding: 13px 4px;
  background: #fafcfc;
  border-right: 1px solid #edf1f5;
}
.screen i {
  display: block;
  background: #e3ebf0;
  border-radius: 3px;
  height: 6px;
  margin: 8px 2px;
}
.side i:nth-child(3) {
  background: #95ded0;
  height: 12px;
}
.module {
  flex: 1;
  min-width: 0;
  padding: 11px 8px;
}
.top,
.tools,
.tiles,
.list div,
.days,
.lanes,
.trail {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 4px;
}
.top {
  height: 24px;
  color: #254455;
  font-size: 12px;
}
.cta {
  background: #008c7d;
  color: white;
  border-radius: 3px;
  padding: 4px;
}
.tools,
.tiles,
.strip,
.days {
  margin: 10px 0;
}
.tools i,
.tiles i,
.days i,
.lanes i,
.list i {
  flex: 1;
}
.tools i,
.tools span {
  margin: 0;
  border: 1px solid #dce4ec;
  border-radius: 4px;
  background: white;
  padding: 4px;
  height: 15px;
}
.tiles i {
  height: 29px;
  margin: 0;
  background: #d9f3ec;
}
.tiles i:nth-child(odd) {
  background: #e1ebfc;
}
.strip {
  background: #e2f6f2;
  padding: 10px;
}
.list div {
  padding: 4px;
  border-bottom: 1px solid #edf1f4;
}
.list div:first-child {
  background: #edf4fa;
}
.lanes i {
  height: 63px;
  background: linear-gradient(#b3dcd7 15%, #eff6f9 15%);
}
.trail {
  border-top: 2px dashed #57ad9e;
  margin: 30px 13px;
}
.trail i {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: #4bb9a8;
  margin-top: -10px;
}
.gantt i {
  width: 40%;
  height: 10px;
  background: #76c8b8;
}
.gantt i:nth-child(2) {
  margin-left: 25%;
  background: #a1b5ed;
}
.gantt i:last-child {
  margin-left: 55%;
}
.sheet i {
  height: 18px;
}
.pin {
  position: absolute;
  border-radius: 50%;
  width: 24px;
  height: 24px;
  color: white;
  background: #4279ae;
  box-shadow: 0 0 0 2px white;
  transform: translate(-50%, -50%);
  font-size: 13px;
  font-weight: 700;
}
.pin.on {
  background: #007f72;
  box-shadow: 0 0 0 4px #50d9be5e;
}
.legend button {
  padding: 7px 10px;
  text-align: left;
  width: 100%;
  border-radius: 7px;
  font-size: 13px;
  line-height: 1.45;
}
.legend button.on {
  background: #e0f5f0;
  color: #00685d;
}
@container (max-width:555px) {
  .chain {
    flex-direction: column;
  }
  .chain svg {
    transform: rotate(90deg);
    height: 13px;
  }
  .chain button {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding: 8px 12px;
  }
  .chain small {
    margin: 0;
  }
  .split {
    grid-template-columns: 1fr;
  }
}
</style>
