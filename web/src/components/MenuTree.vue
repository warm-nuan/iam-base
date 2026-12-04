<template>
  <template v-for="m in menus" :key="m.id">
    <el-sub-menu v-if="m.children && m.children.length" :index="m.path || String(m.id)">
      <template #title>
        <el-icon v-if="m.icon"><component :is="m.icon" /></el-icon>
        <span>{{ m.name }}</span>
      </template>
      <MenuTree :menus="m.children" />
    </el-sub-menu>
    <el-menu-item v-else :index="m.path">
      <el-icon v-if="m.icon"><component :is="m.icon" /></el-icon>
      <template #title>{{ m.name }}</template>
    </el-menu-item>
  </template>
</template>

<script setup lang="ts">
import type { MenuNode } from '@/stores/auth'

defineOptions({ name: 'MenuTree' })
defineProps<{ menus: MenuNode[] }>()
</script>
