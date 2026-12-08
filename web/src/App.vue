<template>
  <el-config-provider :locale="epLocale">
    <router-view />
  </el-config-provider>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import en from 'element-plus/es/locale/lang/en'
import { i18n } from '@/i18n'

/* Element Plus 内置文案（分页、空数据等）跟随应用语言切换 */
const epLocale = computed(() => (i18n.global.locale.value === 'en-US' ? en : zhCn))
</script>
