import { defineStore } from 'pinia'
import { ref } from 'vue'
import { authApi } from '@/api/system'

export interface MenuNode {
  id: number
  parentId: number
  name: string
  menuType: number
  path: string
  component: string
  perms: string
  icon: string
  sort: number
  visible: number
  children?: MenuNode[]
}

export const useAuthStore = defineStore('auth', () => {
  const userInfo = ref<{
    id: number
    username: string
    nickname: string
    perms: string[]
  } | null>(null)
  const menus = ref<MenuNode[]>([])
  const loaded = ref(false)

  async function fetchProfile() {
    const me: any = await authApi.me()
    const menuTree: any = await authApi.menus()
    userInfo.value = me
    menus.value = menuTree
    loaded.value = true
  }

  function hasPerm(perm?: string) {
    if (!perm) return true
    const perms = userInfo.value?.perms || []
    return perms.includes('*') || perms.includes(perm)
  }

  function reset() {
    userInfo.value = null
    menus.value = []
    loaded.value = false
  }

  return { userInfo, menus, loaded, fetchProfile, hasPerm, reset }
})
