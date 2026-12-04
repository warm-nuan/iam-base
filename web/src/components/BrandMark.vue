<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 32 32"
    fill="none"
    class="brand-mark"
    aria-hidden="true"
  >
    <defs>
      <linearGradient
        :id="gid"
        x1="0"
        y1="0"
        x2="32"
        y2="32"
        gradientUnits="userSpaceOnUse"
      >
        <stop stop-color="#4F7CFF" />
        <stop offset="1" stop-color="#22D3EE" />
      </linearGradient>
    </defs>
    <!-- 外六边形：访问控制的边界 -->
    <path
      d="M16 2.5 27.4 9.1v13.8L16 29.5 4.6 22.9V9.1L16 2.5Z"
      :stroke="`url(#${gid})`"
      stroke-width="2.2"
      stroke-linejoin="round"
    />
    <!-- 内核：身份节点 -->
    <circle cx="16" cy="16" r="5" :fill="`url(#${gid})`" />
    <circle cx="16" cy="16" r="2" fill="#0B1226" />
  </svg>
</template>

<script setup lang="ts">
import { useId } from 'vue'

withDefaults(defineProps<{ size?: number }>(), { size: 28 })

/** useId 可能含 ":"> 等字符，清洗成 url(#...) 可用的渐变 id */
const gid =
  'bm' + (useId() || Math.random().toString(36).slice(2)).replace(/[^a-zA-Z0-9_-]/g, '')
</script>

<style scoped>
.brand-mark {
  filter: drop-shadow(0 0 10px rgba(79, 124, 255, 0.45));
}
</style>
