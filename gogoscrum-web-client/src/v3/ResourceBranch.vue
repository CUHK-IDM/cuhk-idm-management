<script setup>
defineProps({ items: Array, level: { type: Number, default: 0 } })
</script>
<template>
  <ul class="branches" :class="{ roots: !level }">
    <li v-for="node in items" :key="node.key" :style="{ flexGrow: node.leaves }">
      <div class="node" :class="{ gateway: !level, terminal: level && !node.children.length }">
        <strong>{{ node.name }}</strong
        ><small v-if="node.note">{{ node.note }}</small>
      </div>
      <ResourceBranch v-if="node.children.length" :items="node.children" :level="level + 1" />
    </li>
  </ul>
</template>
<style scoped>
.branches {
  display: flex;
  align-items: flex-start;
  padding: 0;
  margin: 0;
  list-style: none;
  position: relative;
  width: 100%;
  justify-content: center;
}
.branches li {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  flex-basis: 0;
  min-width: 132px;
  padding-top: 21px;
}
.node {
  width: calc(100% - 16px);
  max-width: 325px;
  box-sizing: border-box;
  border-radius: 10px;
  background: var(--el-bg-color);
  padding: 11px 8px;
  text-align: center;
  border: 1px solid var(--el-border-color);
  line-height: 1.45;
  position: relative;
}
.node strong {
  font-size: 14px;
}
.node small {
  display: block;
  font-size: 12px;
  margin-top: 4px;
  white-space: pre-line;
}
.node.gateway {
  background: #09695f;
  color: white;
  border-color: #09695f;
  max-width: 420px;
  padding: 13px 12px;
}
.gateway strong {
  font-size: 17px;
}
.node.gateway small {
  color: #e4fffa;
}
.node.terminal {
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}
.branches:not(.roots) {
  padding-top: 20px;
}
.branches:not(.roots):before,
.branches:not(.roots) > li:before,
.branches:not(.roots) > li:after {
  content: '';
  position: absolute;
  top: 0;
  height: 20px;
  width: 50%;
  border-color: var(--wire);
  border-style: var(--pattern);
  border-width: 0;
}
.branches:not(.roots):before {
  left: 50%;
  width: 0;
  border-left-width: 2px;
}
.branches:not(.roots) > li:before {
  left: 0;
  border-top-width: 2px;
}
.branches:not(.roots) > li:after {
  left: 50%;
  border-width: 2px 0 0 2px;
}
.branches:not(.roots) > li:first-child:before {
  display: none;
}
.branches:not(.roots) > li:last-child:after {
  border-top-width: 0;
  width: 0;
}
.branches:not(.roots) > li > .node:before {
  content: '';
  position: absolute;
  left: calc(50% - 4px);
  top: -7px;
  border-width: 6px 5px 0;
  border-color: var(--wire) transparent transparent;
  border-style: solid;
  z-index: 1;
}
.roots > li {
  padding-top: 0;
}
@media (max-width: 850px) {
  .branches {
    display: block;
  }
  .branches li {
    min-width: 0;
    display: block;
    padding-top: 14px;
  }
  .branches:not(.roots) {
    padding: 0 0 0 15px;
    box-sizing: border-box;
  }
  .branches:not(.roots):before,
  .branches:not(.roots) > li:before,
  .branches:not(.roots) > li:after,
  .branches:not(.roots) > li > .node:before {
    display: none;
  }
  .branches:not(.roots) {
    border-left: 2px var(--pattern) var(--wire);
    margin-left: 12px;
    width: calc(100% - 12px);
  }
  .node,
  .node.gateway {
    max-width: none;
    width: 100%;
    text-align: left;
    padding: 8px 12px;
  }
  .roots > li + li {
    margin-top: 18px;
  }
}
</style>
