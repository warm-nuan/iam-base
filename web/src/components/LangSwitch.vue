<template>
  <el-dropdown popper-class="iam-lang-popper" trigger="click" @command="onCommand">
    <button class="lang-btn" type="button" :title="$t('layout.language')">
      <span class="lang-label mono">{{ current === 'zh-CN' ? '中' : 'EN' }}</span>
    </button>
    <template #dropdown>
      <el-dropdown-menu>
        <div class="lang-head">{{ $t('layout.language') }}</div>
        <el-dropdown-item v-for="l in LOCALES" :key="l.value" :command="l.value">
          <span>{{ l.label }}</span>
          <el-icon v-if="current === l.value" class="lang-check"><Check /></el-icon>
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { Check } from '@element-plus/icons-vue'
import { i18n, setLocale, LOCALES, type AppLocale } from '@/i18n'

/** 中英文切换入口：顶栏与登录页复用，按钮样式与 ghost-btn 同族 */
const current = computed(() => i18n.global.locale.value as AppLocale)

function onCommand(locale: string) {
  setLocale(locale as AppLocale)
}
</script>

<style scoped>
.lang-btn {
  height: 34px;
  min-width: 34px;
  padding: 0 8px;
  flex: none;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.28);
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
  cursor: pointer;
  transition: all 0.15s ease;
}

.lang-btn:hover {
  border-color: rgba(255, 255, 255, 0.5);
  background: rgba(255, 255, 255, 0.18);
}

.lang-label {
  font-size: 12px;
  letter-spacing: 0.04em;
}
</style>

<style>
/* 语言菜单浮层（teleport 到 body，需全局样式），暗色配色跟随 iam-user-popper */
.iam-lang-popper .lang-head {
  padding: 8px 12px 6px;
  font-size: 10.5px;
  letter-spacing: 0.14em;
  color: var(--iam-text-3);
}

.iam-lang-popper .el-dropdown-menu__item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  min-width: 140px;
}

.iam-lang-popper .lang-check {
  color: #fdba74;
}
</style>
