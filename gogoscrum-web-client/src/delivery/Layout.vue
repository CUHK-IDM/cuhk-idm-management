<script setup>
defineProps({ title: String, caption: String })
</script>
<template>
  <section class="delivery-page">
    <header>
      <div>
        <h2>{{ title }}</h2>
        <p>{{ caption }}</p>
      </div>
      <div class="tools"><slot name="actions" /></div>
    </header>
    <slot />
  </section>
</template>
<style>
.fold-label { cursor:pointer; color:var(--el-color-primary); margin: 8px 0 16px; }
.delivery-page {
  --line: var(--el-border-color-lighter);
  --well: light-dark(#f3f6f9,#222932);
  --muted: light-dark(#68778c,#acb9cb);
  --el-text-color-secondary:var(--muted);
  --el-border-radius-base:8px;
  background:var(--el-bg-color);
  scrollbar-width:thin;
  height: 100%;
  box-sizing: border-box;
  overflow: auto;
  padding: 24px clamp(18px,2vw,36px) 32px;
  color: var(--el-text-color-primary);
  font-size: 14px;
}
.delivery-page header,
.delivery-page .tools,
.delivery-tools {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.delivery-page header {
  margin-bottom: 18px;
}
.delivery-page h2 {
  font-size: 24px;
  letter-spacing: 0;
  margin: 0;
  font-weight: 600;
}
.delivery-page p {
  margin: 5px 0 0;
  color: var(--el-text-color-secondary);
  line-height: 1.7;
}
.delivery-page .el-table {
  --el-table-header-bg-color: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  --el-table-header-bg-color:var(--well);
  --el-table-header-text-color:var(--el-text-color-regular);
}
.delivery-page > header .el-button--primary:not(.is-link,.is-text,.is-plain) {color:white;min-height:35px}
.delivery-page .el-button--primary:not(.is-link,.is-text,.is-plain,.is-disabled) {color:white}
.delivery-page .el-table td,
.delivery-page .el-table th {
  padding: 12px 0;
}
.delivery-page .el-select,
.delivery-tools .el-select {
  width: 150px;
}
.delivery-page .el-button + .el-button {
  margin: 0;
}
.delivery-card {
  padding: 18px 20px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 14px;
  box-shadow:0 2px 8px #192b4206;
  background: var(--el-bg-color);
  margin-bottom: 16px;
}
.delivery-tools {
  justify-content: flex-start;
  margin-bottom: 18px;
}
.delivery-muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.7;
}
.delivery-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 18px;
}
.delivery-grid .el-select {
  width: 100%;
}
.delivery-grid label {
  display: block;
  font-size: 13px;
  margin-bottom: 5px;
  color: var(--el-text-color-regular);
}
.delivery-wide {
  grid-column: 1/-1;
}
.delivery-drawer .el-drawer__header {
  margin-bottom: 12px;
}
.delivery-drawer h3 {
  font-size: 16px;
  margin: 8px 0 16px;
}
@media (max-width: 760px) {
  .delivery-grid {
    grid-template-columns: 1fr;
  }
  .delivery-page {
    padding: 15px;
  }
}
</style>
