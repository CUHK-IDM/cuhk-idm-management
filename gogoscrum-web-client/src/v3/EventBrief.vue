<script setup>
import { computed } from 'vue'
import { eventLines } from './eventBrief'
const props = defineProps({ text: String })
const lines = computed(() => eventLines(props.text))
</script>

<template>
  <span class="event-brief">
    <span v-for="(line,i) in lines" :key="i" class="event-line">
      <b v-if="line.label" class="event-label">{{ line.label }}</b>
      <span class="event-body">
        <template v-for="(part,j) in line.parts" :key="j">
          <strong v-if="part.time" class="event-time">{{ part.text }}</strong>
          <template v-else>{{ part.text }}</template>
        </template>
      </span>
    </span>
  </span>
</template>

<style scoped>
.event-line { display:block; white-space:pre-line; overflow-wrap:anywhere; }
.event-line + .event-line { margin-top:.55em; }
.event-line:empty { min-height:.4em; }
.event-brief .event-label { font-weight:700; margin-right:.65em; color:var(--el-text-color-primary); }
.event-brief .event-time { display:inline; font-weight:700; color:#006d63; white-space:normal; }
</style>
