import { defineStore } from 'pinia'
import { ref } from 'vue'
import { authApi } from '@/api/system'
import { clearTokens, loadTokens } from '@/api/http'
import { resetDynamicRoutes } from '@/router'

export interface MenuNode {
  /** 后端 Long 序列化为字符串（19 位雪花 id 超出 JS 安全整数） */
  id: string
  parentId: string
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
    email?: string
    phone?: string
    perms: string[]
  } | null>(null)
  const menus = ref<MenuNode[]>([])
  const loaded = ref(false)
  /** 仍使用默认密码：控制台弹出不可关闭的强制改密窗（/me 实时计算） */
  const mustChangePassword = ref(false)

  async function fetchProfile() {
    const me: any = await authApi.me()
    const menuTree: any = await authApi.menus()
    userInfo.value = me
    menus.value = menuTree
    mustChangePassword.value = !!me.mustChangePassword
    loaded.value = true
  }

  /** 改密成功后由强制弹窗调用；基本信息同步就地更新（顶栏昵称即时生效） */
  function patchProfile(patch: { nickname?: string; email?: string; phone?: string }) {
    if (userInfo.value) Object.assign(userInfo.value, patch)
  }

  function clearMustChangePassword() {
    mustChangePassword.value = false
  }

  function hasPerm(perm?: string) {
    if (!perm) return true
    const perms = userInfo.value?.perms || []
    return perms.includes('*') || perms.includes(perm)
  }

  /** 登出：吊销 refresh token（尽力而为）并清空本地状态，跳转由调用方处理 */
  async function logout() {
    const t = loadTokens()
    if (t?.refreshToken) {
      try {
        await authApi.logout(t.refreshToken)
      } catch {
        /* 登出接口失败也继续本地清理 */
      }
    }
    clearTokens()
    reset()
  }

  /** 清空本地会话状态（含上一个账号的动态路由）；换账号登录前必须调用，否则沿用旧菜单与旧权限 */
  function reset() {
    userInfo.value = null
    menus.value = []
    loaded.value = false
    mustChangePassword.value = false
    resetDynamicRoutes()
  }

  return {
    userInfo,
    menus,
    loaded,
    mustChangePassword,
    fetchProfile,
    patchProfile,
    clearMustChangePassword,
    hasPerm,
    logout,
    reset,
  }
})
