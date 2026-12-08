import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import router, { buildDynamicRoutes, resetDynamicRoutes } from '@/router'
import { useAuthStore, type MenuNode } from '@/stores/auth'
import { authApi } from '@/api/system'
import { clearTokens, loadTokens } from '@/api/http'

vi.mock('@/api/system', () => ({
  authApi: { me: vi.fn(), menus: vi.fn(), logout: vi.fn() },
}))
vi.mock('@/api/http', () => ({ loadTokens: vi.fn(), clearTokens: vi.fn() }))
// 路由的懒加载组件不必真的编译：这里只需要路由表与守卫的行为
vi.mock('@/views/login/LoginView.vue', () => ({ default: { template: '<div>login</div>' } }))
vi.mock('@/layouts/AdminLayout.vue', () => ({ default: { template: '<router-view />' } }))
vi.mock('@/views/dashboard/index.vue', () => ({ default: { template: '<div>dashboard</div>' } }))
vi.mock('@/views/system/user/index.vue', () => ({ default: { template: '<div>user</div>' } }))
vi.mock('@/views/system/role/index.vue', () => ({ default: { template: '<div>role</div>' } }))

const meApi = vi.mocked(authApi.me)
const menusApi = vi.mocked(authApi.menus)

function menu(id: string, menuType: number, path: string, component: string, children: MenuNode[] = []): MenuNode {
  return { id, parentId: '0', name: `菜单${id}`, menuType, path, component, perms: '', icon: '', sort: 0, visible: 1, children }
}

/** 系统管理(1) → 用户管理(2) / 角色管理(10)，外加各自按钮 */
function seedLikeMenus(): MenuNode[] {
  return [
    menu('100', 2, '/dashboard', 'dashboard/index'),
    menu('1', 1, '/system', '', [
      menu('2', 2, '/system/user', 'system/user/index', [menu('3', 3, '', '')]),
      menu('10', 2, '/system/role', 'system/role/index'),
    ]),
  ]
}

async function signedInAs(menus: MenuNode[]): Promise<ReturnType<typeof useAuthStore>> {
  // 换账号 = 先清掉上一个账号的动态路由（http.ts 的 gotoLogin / store.reset 在真实流程里会做）
  resetDynamicRoutes()
  vi.mocked(loadTokens).mockReturnValue({ accessToken: 'a', refreshToken: 'r' })
  meApi.mockResolvedValue({ id: 2, username: 'ops', nickname: 'ops', perms: ['user:list'] } as never)
  menusApi.mockResolvedValue(menus as never)
  const store = useAuthStore()
  await store.fetchProfile()
  buildDynamicRoutes(store.menus)
  return store
}

describe('动态路由', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    resetDynamicRoutes()
    useAuthStore().reset()
    vi.mocked(loadTokens).mockReturnValue(null)
    vi.mocked(clearTokens).mockReset()
  })

  it('只为页面（menuType=2）注册路由，挂在布局之下', () => {
    buildDynamicRoutes(seedLikeMenus())

    expect(router.hasRoute('menu-100')).toBe(true)
    expect(router.hasRoute('menu-2')).toBe(true)
    expect(router.hasRoute('menu-10')).toBe(true)
    expect(router.hasRoute('menu-1')).toBe(false) // 目录本身不占路由
    expect(router.hasRoute('menu-3')).toBe(false) // 按钮只用于权限
    expect(router.resolve('/system/user').name).toBe('menu-2')
  })

  it('组件文件不存在的菜单被跳过并给出警告', () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    buildDynamicRoutes([menu('9', 2, '/biz/gone', 'biz/gone/index')])

    expect(router.hasRoute('menu-9')).toBe(false)
    expect(warn).toHaveBeenCalledWith(expect.stringContaining('biz/gone/index'))
  })

  it('未命中的路径由兜底路由接住', () => {
    buildDynamicRoutes(seedLikeMenus())

    expect(router.resolve('/no/such/page').name).toBe('iam-catchall')
    expect(router.resolve('/no/such/page').matched[0].name).toBe('iam-catchall')
  })

  it('reset 移除全部动态路由（含兜底），之后可以按另一个账号的菜单重建', () => {
    buildDynamicRoutes(seedLikeMenus())
    resetDynamicRoutes()

    expect(router.hasRoute('menu-100')).toBe(false)
    expect(router.hasRoute('menu-2')).toBe(false)
    expect(router.hasRoute('iam-catchall')).toBe(false)

    buildDynamicRoutes([menu('100', 2, '/dashboard', 'dashboard/index')])
    expect(router.hasRoute('menu-100')).toBe(true)
    expect(router.hasRoute('menu-2')).toBe(false)
  })
})

describe('路由守卫', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    resetDynamicRoutes()
    useAuthStore().reset()
    vi.mocked(loadTokens).mockReturnValue(null)
    vi.mocked(clearTokens).mockReset()
  })

  it('没有 token 时，任何页面都先去登录页', async () => {
    await router.push('/system/user')
    expect(router.currentRoute.value.path).toBe('/login')

    await router.push('/no/such/page')
    expect(router.currentRoute.value.path).toBe('/login')
  })

  it('登录页本身不需要 token', async () => {
    await router.push('/login')
    expect(router.currentRoute.value.path).toBe('/login')
  })

  it('有 token 但还没加载过：先拉 /me 与菜单、注册路由，再放行到目标页', async () => {
    vi.mocked(loadTokens).mockReturnValue({ accessToken: 'a', refreshToken: 'r' })
    meApi.mockResolvedValue({ id: 2, username: 'ops', nickname: 'ops', perms: [] } as never)
    menusApi.mockResolvedValue(seedLikeMenus() as never)

    await router.push('/system/role')

    expect(meApi).toHaveBeenCalledTimes(1)
    expect(router.currentRoute.value.path).toBe('/system/role')
    expect(router.currentRoute.value.name).toBe('menu-10')
    expect(router.currentRoute.value.matched[0].name).toBe('layout')
  })

  it('拉取个人资料失败（token 已失效）时回到登录页', async () => {
    vi.mocked(loadTokens).mockReturnValue({ accessToken: 'a', refreshToken: 'r' })
    meApi.mockRejectedValue(new Error('401'))

    await router.push('/dashboard')

    expect(router.currentRoute.value.path).toBe('/login')
    expect(router.hasRoute('iam-catchall')).toBe(false)
  })

  it('根路径跳到当前账号的第一个可用菜单', async () => {
    await signedInAs(seedLikeMenus())
    await router.push('/')
    expect(router.currentRoute.value.path).toBe('/dashboard')

    // 菜单里第一个是「用户管理」的账号，落到它自己的第一个页面，而不是写死的首页
    await signedInAs([menu('2', 2, '/system/user', 'system/user/index')])
    await router.push('/')
    expect(router.currentRoute.value.path).toBe('/system/user')
  })

  it('一个菜单都没有的账号停在布局根路径（空侧边栏），而不是无限重定向到白屏', async () => {
    // 之前：根路径 → 写死的 /dashboard → 没有这条路由 → 落到兜底 → 兜底又跳 /dashboard → 栈溢出
    await signedInAs([])

    await router.push('/')

    expect(router.currentRoute.value.path).toBe('/')
    expect(router.currentRoute.value.name).toBe('layout')
  })

  it('兜底路由跳到当前账号第一个已注册的页面，而不是写死的首页', async () => {
    await signedInAs([menu('10', 2, '/system/role', 'system/role/index')])

    await router.push('/no/such/page')

    expect(router.currentRoute.value.path).toBe('/system/role')

    // 一个页面都没注册时兜底回到根路径，守卫放行：同样不会打转
    await signedInAs([])
    await router.push('/no/such/page')
    expect(router.currentRoute.value.path).toBe('/')
  })

  it('第一个菜单的组件文件缺失时，落到下一个能打开的页面', async () => {
    await signedInAs([menu('9', 2, '/biz/gone', 'biz/gone/index'), menu('2', 2, '/system/user', 'system/user/index')])
    // 上一个用例可能已经停在根路径：先离开，否则这次 push 会被当成重复导航而不走守卫
    await router.push('/login')

    await router.push('/')

    expect(router.currentRoute.value.path).toBe('/system/user')
  })

  it('已加载过的会话直接放行，不重复请求', async () => {
    await signedInAs(seedLikeMenus())
    meApi.mockClear()

    await router.push('/system/user')
    await router.push('/system/role')

    expect(meApi).not.toHaveBeenCalled()
    expect(router.currentRoute.value.path).toBe('/system/role')
  })
})
