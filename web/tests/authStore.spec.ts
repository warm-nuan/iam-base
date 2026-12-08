import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useAuthStore } from '@/stores/auth'
import { authApi } from '@/api/system'
import { clearTokens, loadTokens } from '@/api/http'
import { resetDynamicRoutes } from '@/router'

vi.mock('@/api/system', () => ({
  authApi: { me: vi.fn(), menus: vi.fn(), logout: vi.fn() },
}))
vi.mock('@/api/http', () => ({ loadTokens: vi.fn(), clearTokens: vi.fn() }))
vi.mock('@/router', () => ({ resetDynamicRoutes: vi.fn() }))

const meApi = vi.mocked(authApi.me)
const menusApi = vi.mocked(authApi.menus)
const logoutApi = vi.mocked(authApi.logout)

function signIn(perms: string[]) {
  const store = useAuthStore()
  store.userInfo = { id: 2, username: 'ops', nickname: '运维', perms }
  return store
}

describe('useAuthStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(loadTokens).mockReturnValue(null)
    vi.mocked(clearTokens).mockReset()
    vi.mocked(resetDynamicRoutes).mockReset()
  })

  describe('hasPerm', () => {
    it('没有要求权限点时恒为 true', () => {
      expect(useAuthStore().hasPerm()).toBe(true)
      expect(useAuthStore().hasPerm(undefined)).toBe(true)
      expect(useAuthStore().hasPerm('')).toBe(true)
    })

    it('按 /me 返回的权限点判断', () => {
      const store = signIn(['user:list', 'user:create'])
      expect(store.hasPerm('user:list')).toBe(true)
      expect(store.hasPerm('user:delete')).toBe(false)
    })

    it('super_admin 的 "*" 覆盖一切权限点', () => {
      expect(signIn(['*']).hasPerm('anything:atAll')).toBe(true)
    })

    it('尚未拿到用户信息时除「不要求」外一律 false', () => {
      expect(useAuthStore().hasPerm('user:list')).toBe(false)
      expect(signIn([]).hasPerm('user:list')).toBe(false)
    })
  })

  describe('fetchProfile', () => {
    it('一次拉取用户信息、权限点与动态菜单，并计算强制改密标记', async () => {
      meApi.mockResolvedValue({
        id: 2, username: 'ops', nickname: '运维', email: 'ops@example.com', phone: '',
        perms: ['user:list'], mustChangePassword: true,
      } as never)
      menusApi.mockResolvedValue([{ id: '100', path: '/dashboard', name: '首页' }] as never)
      const store = useAuthStore()
      expect(store.loaded).toBe(false)

      await store.fetchProfile()

      expect(store.loaded).toBe(true)
      expect(store.userInfo?.username).toBe('ops')
      expect(store.mustChangePassword).toBe(true)
      expect(store.menus.map((m) => m.path)).toEqual(['/dashboard'])
      expect(store.hasPerm('user:list')).toBe(true)
    })

    it('默认密码已修改时强制改密标记为 false', async () => {
      meApi.mockResolvedValue({
        id: 2, username: 'ops', nickname: 'ops', perms: [], mustChangePassword: false,
      } as never)
      menusApi.mockResolvedValue([] as never)

      await useAuthStore().fetchProfile()

      expect(useAuthStore().mustChangePassword).toBe(false)
    })

    it('/me 失败时不留下半截状态', async () => {
      meApi.mockRejectedValue(new Error('401'))
      menusApi.mockResolvedValue([{ id: '1' }] as never)
      const store = useAuthStore()
      store.reset()

      await expect(store.fetchProfile()).rejects.toThrow('401')

      expect(store.loaded).toBe(false)
      expect(store.userInfo).toBeNull()
      expect(store.menus).toEqual([])
    })
  })

  it('patchProfile 就地更新基本信息，不替换整个用户对象', () => {
    const store = signIn(['user:list'])
    const before = store.userInfo

    store.patchProfile({ nickname: '新昵称', email: 'new@example.com' })

    expect(store.userInfo).toBe(before)
    expect(store.userInfo?.nickname).toBe('新昵称')
    expect(store.userInfo?.email).toBe('new@example.com')
    expect(store.userInfo?.username).toBe('ops')
  })

  it('clearMustChangePassword 只清标记', () => {
    const store = signIn(['user:list'])
    store.mustChangePassword = true

    store.clearMustChangePassword()

    expect(store.mustChangePassword).toBe(false)
    expect(store.userInfo?.username).toBe('ops')
  })

  describe('reset', () => {
    it('清空上一个账号的菜单 / 权限 / 标记，并移除其动态路由', () => {
      const store = signIn(['user:create'])
      store.menus = [{ id: '2', path: '/system/user', name: '用户管理' } as never]
      store.loaded = true
      store.mustChangePassword = true

      store.reset()

      expect(store.userInfo).toBeNull()
      expect(store.menus).toEqual([])
      expect(store.loaded).toBe(false)
      expect(store.mustChangePassword).toBe(false)
      // 不清动态路由的话，换一个权限更小的账号登录，旧账号的页面路由仍然存在
      expect(resetDynamicRoutes).toHaveBeenCalledTimes(1)
      expect(store.hasPerm('user:create')).toBe(false)
    })
  })

  describe('logout', () => {
    it('有 refresh token 时先吊销它，再清空本地状态', async () => {
      signIn(['user:list'])
      vi.mocked(loadTokens).mockReturnValue({ accessToken: 'a', refreshToken: 'r' })
      logoutApi.mockResolvedValue(undefined as never)

      await useAuthStore().logout()

      expect(logoutApi).toHaveBeenCalledWith('r')
      expect(clearTokens).toHaveBeenCalledTimes(1)
      expect(resetDynamicRoutes).toHaveBeenCalledTimes(1)
      expect(useAuthStore().userInfo).toBeNull()
    })

    it('登出接口失败也照常完成本地清理', async () => {
      signIn(['user:list'])
      vi.mocked(loadTokens).mockReturnValue({ accessToken: 'a', refreshToken: 'r' })
      logoutApi.mockRejectedValue(new Error('Network Error'))

      await expect(useAuthStore().logout()).resolves.toBeUndefined()

      expect(clearTokens).toHaveBeenCalledTimes(1)
      expect(useAuthStore().loaded).toBe(false)
    })

    it('没有 refresh token 时不调接口', async () => {
      await useAuthStore().logout()

      expect(logoutApi).not.toHaveBeenCalled()
      expect(clearTokens).toHaveBeenCalledTimes(1)
    })
  })
})
