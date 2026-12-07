<template>
  <el-pagination
    layout="total, prev, pager, next, sizes"
    :page-sizes="PAGE_SIZES"
    :total="total"
    :current-page="page"
    :page-size="size"
    @update:current-page="$emit('update:page', $event)"
    @update:page-size="$emit('update:size', $event)"
    @change="$emit('change')"
  />
</template>

<script setup lang="ts">
import { PAGE_SIZES } from '@/constants'

/** 全站统一分页:每页条数选项、布局只在这里维护 */
defineProps<{ total: number; page: number; size: number }>()

defineEmits<{
  'update:page': [value: number]
  'update:size': [value: number]
  change: []
}>()
</script>
