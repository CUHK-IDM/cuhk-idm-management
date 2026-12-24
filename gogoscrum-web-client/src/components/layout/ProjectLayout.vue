<script setup>
import { useRoute } from 'vue-router'
import { computed, watch, ref, onMounted, onBeforeUnmount } from 'vue'
import DeliveryNav from '@/v3/Nav.vue'
import TaskDrawer from '@/v3/TaskDrawer.vue'
const narrow = window.matchMedia('(max-width: 1050px)')
const collapsed = ref(narrow.matches || localStorage.getItem('sidebar') === 'small')
const route = useRoute()
const settingTabs = [
  ['项目信息', 'details'],
  ['成员与小组', 'teams'],
  ['标签管理', 'tags']
]
const localPage = computed(() => route.path.split('/').slice(3).join('/'))
const tabs = computed(() => (settingTabs.some((t) => t[1] === localPage.value) ? settingTabs : []))
const active = computed(() => tabs.value.find((t) => localPage.value.startsWith(t[1]))?.[1])
// 打开任务抽屉（?task=）和 V3 页面自己维护的参数（迭代、页签）不重建页面，其余查询参数变化照常重建。
const viewKey = (r) => {
  const q = { ...r.query }
  for (const k of ['task', 'intent', 'sprint', 'view', 'tab']) delete q[k]
  return r.path + '?' + new URLSearchParams(q).toString()
}
watch(
  () => route.fullPath,
  () => {
    if (window.matchMedia('(max-width: 760px)').matches) collapsed.value = true
  }
)
function adapt() {
  collapsed.value = narrow.matches || localStorage.getItem('sidebar') === 'small'
}
function toggle() {
  collapsed.value = !collapsed.value
  localStorage.setItem('sidebar', collapsed.value ? 'small' : 'full')
}
onMounted(() => narrow.addEventListener('change', adapt))
onBeforeUnmount(() => narrow.removeEventListener('change', adapt))
</script>
<template>
  <div class="project-layout-container">
    <aside class="left-side-bar" :class="{ collapsed }">
      <el-button
        text
        :icon="collapsed ? 'Expand' : 'Fold'"
        @click="toggle"
        :aria-label="collapsed ? '展开导航' : '收起导航'"
        ><span v-if="!collapsed">项目菜单</span></el-button
      >
      <DeliveryNav :collapsed="collapsed" />
    </aside>
    <main class="main-content" :class="{ 'has-page-tabs': tabs.length }">
      <nav v-if="tabs.length" aria-label="页内导航" class="page-tabs">
        <router-link
          v-for="[title, url] in tabs"
          :key="url"
          :to="'/projects/' + route.params.projectId + '/' + url"
          :class="{ current: active === url }"
          >{{ title }}</router-link
        >
      </nav>
      <div class="page-content">
        <router-view v-slot="{ Component, route }"><component :is="Component" :key="viewKey(route)" /></router-view>
      </div>
    </main>
    <TaskDrawer v-if="route.name !== 'Outputs'" />
  </div>
</template>
<style lang="less">
.project-layout-container {
  display: flex;
  height: 100%;
  border-top: 1px solid var(--el-border-color-lighter);
  .left-side-bar {
    width: 204px;
    flex: none;
    overflow: auto;
    padding: 12px 9px;
    box-sizing: border-box;
    border-right: 1px solid var(--el-border-color-lighter);
    > button {
      margin: 0 0 8px 4px;
      color: var(--el-text-color-secondary);
    }
    &.collapsed {
      width: 58px;
      padding: 10px 0;
      .el-menu {
        width: 56px;
      }
      .el-menu-item,
      .el-sub-menu__title,
      .el-menu-tooltip__trigger {
        padding: 0 15px !important;
      }
    }
    .left-menu {
      display: flex;
      flex-direction: column;
      min-height: calc(100% - 52px);
      .project-settings {
        margin-top: auto;
      }
      border: none;
    }
    .el-sub-menu__title,
    .el-menu-item {
      height: 42px;
      line-height: 42px;
      min-width: 0;
      border-radius: 6px;
      font-weight: 500;
    }
    .el-sub-menu .el-menu-item {
      padding-left: 46px !important;
      font-size: 13px;
    }
    .el-menu-item.is-active {
      background: var(--el-color-primary-light-9);
      color: var(--el-color-primary);
      font-weight: 600;
    }
  }
  .page-tabs {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 0 26px;
    padding: 0 clamp(12px, 3vw, 30px);
    border-bottom: 1px solid var(--el-border-color-light);
    a {
      color: var(--el-text-color-regular);
      font-size: 14px;
      line-height: 48px;
      text-decoration: none;
      border-bottom: 2px solid transparent;
    }
    a:hover,
    a.current {
      color: var(--el-color-primary);
    }
    a.current {
      border-bottom-color: currentColor;
      font-weight: 600;
    }
  }
  .main-content {
    .page-content {
      height: 100%;
      min-height: 0;
    }
    &.has-page-tabs {
      display: flex;
      flex-direction: column;
    }
    &.has-page-tabs .page-content {
      flex: 1;
      overflow: auto;
    }
    flex: 1;
    min-width: 0;
    overflow: auto;
    height: 100%;
    .page {
      padding: 22px 30px;
      margin-bottom: 20px;
      .title {
        font-size: 20px;
        font-weight: bold;
        margin-bottom: 30px;
      }
    }
  }
  @media (max-width: 760px) {
    .main-content .page {
      padding: 12px;
    }
    .left-side-bar:not(.collapsed) {
      position: absolute;
      z-index: 100;
      background: var(--el-bg-color);
      height: calc(100% - 60px);
      box-shadow: 4px 4px 12px #0002;
    }
  }
}
</style>
