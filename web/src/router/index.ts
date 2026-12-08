import { createRouter, createWebHistory } from 'vue-router'
import { loadTokens } from '@/api/http'
import { useAuthStore, type MenuNode } from '@/stores/auth'

const viewModules = import.meta.glob('../views/**/*.vue')

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/login/LoginView.vue') },
    {
      path: '/',
      name: 'layout',
      component: () => import('@/layouts/AdminLayout.vue'),
      children: [],
    },
  ],
})

/** 动态注册的路由名（菜单路由 + 兜底路由），登出 / 会话失效时按名移除 */
const dynamicRouteNames: string[] = []
/** 已成功注册的菜单页面路径（按菜单顺序）：根路径与兜底路由都跳到它的第一个 */
const landingPaths: string[] = []

function flattenMenus(menus: MenuNode[]): MenuNode[] {
  const out: MenuNode[] = []
  const walk = (list: MenuNode[]) => {
    for (const m of list) {
      if (m.menuType === 2) out.push(m)
      if (m.children?.length) walk(m.children)
    }
  }
  walk(menus)
  return out
}

const CATCHALL = 'iam-catchall'

export function buildDynamicRoutes(menus: MenuNode[]) {
  for (const m of flattenMenus(menus)) {
    const comp = viewModules[`../views/${m.component}.vue`]
    if (comp) {
      router.addRoute('layout', {
        path: m.path,
        name: `menu-${m.id}`,
        component: comp,
      })
      dynamicRouteNames.push(`menu-${m.id}`)
      landingPaths.push(m.path)
    } else {
      console.warn(`[router] 菜单 ${m.name} 的组件 ${m.component} 不存在`)
    }
  }
  // 跳转目标必须是一个真实存在的路由，且在导航时求值：写死 '/dashboard' 的话，
  // 账号没有首页菜单时它会落到这条兜底路由，兜底再跳回 '/dashboard'——无限重定向直到栈溢出。
  // 一个页面都没有的账号停在布局根路径（空侧边栏），而不是白屏
  router.addRoute({ name: CATCHALL, path: '/:pathMatch(.*)*', redirect: () => landingPaths[0] ?? '/' })
  dynamicRouteNames.push(CATCHALL)
}

/**
 * 移除上一个账号注册的动态路由。路由表是模块级状态：不清理的话，同一标签页
 * 换一个权限更小的账号登录，上一个账号的页面路由仍然存在（接口会被后端 403，
 * 但页面能进、菜单与权限对不上）。
 */
export function resetDynamicRoutes() {
  for (const name of dynamicRouteNames) router.removeRoute(name)
  dynamicRouteNames.length = 0
  landingPaths.length = 0
}

router.beforeEach(async (to) => {
  if (to.path === '/login') return true
  const tokens = loadTokens()
  if (!tokens?.accessToken) return '/login'
  const store = useAuthStore()
  if (!store.loaded) {
    try {
      await store.fetchProfile()
      buildDynamicRoutes(store.menus)
      return { ...to, replace: true }
    } catch {
      return '/login'
    }
  }
  // 根路径不渲染内容：重定向到该账号第一个已注册的菜单页面；一个都没有时留在根路径展示空布局
  if (to.path === '/') {
    const first = landingPaths[0]
    return first ? { path: first, replace: true } : true
  }
  return true
})

export default router
