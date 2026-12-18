<template>
  <div class="setting-edit-page page">
    <div class="title">{{ $t('settingEdit.title') }}</div>
    <div class="content">
      <div class="setting-item">
        <div class="setting-info">
          <div class="setting-name">{{ $t('settingEdit.fields.allowSignup.label') }}</div>
          <div class="setting-desc">自助注册已关闭。请在用户管理中逐个创建账号或批量导入成员。</div>
        </div>
        <el-switch disabled :model-value="false" />
      </div>
    </div>
  </div>
</template>

<style lang="less" scoped>
.setting-edit-page {
  .content {
    max-width: 680px;
  }

  .setting-item {
    display: flex;
    align-items: center;
    justify-content: space-between;
    border: 1px solid var(--el-border-color-light);
    border-radius: 8px;
    padding: 18px 20px;
    margin-top: 8px;
    gap: 16px;
  }

  .setting-name {
    font-size: 14px;
    font-weight: 500;
    color: var(--el-text-color-primary);
  }

  .setting-desc {
    margin-top: 6px;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  .actions {
    margin-top: 24px;
  }
}
</style>
