import type { Directive } from 'vue'
import { useAuthStore } from '@/stores/auth'

/**
 * v-perm="'user:create'" —— 无权限时直接移除元素。
 * 权限数据来自 /api/admin/auth/me 的 perms（super_admin 为 ["*"]）。
 */
export const permDirective: Directive<HTMLElement, string | undefined> = {
  mounted(el, binding) {
    if (binding.value && !useAuthStore().hasPerm(binding.value)) {
      el.parentNode?.removeChild(el)
    }
  },
}
