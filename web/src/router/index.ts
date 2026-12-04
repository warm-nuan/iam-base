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

let catchallAdded = false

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

export function buildDynamicRoutes(menus: MenuNode[]) {
  for (const m of flattenMenus(menus)) {
    const comp = viewModules[`../views/${m.component}.vue`]
    if (comp) {
      router.addRoute('layout', {
        path: m.path,
        name: `menu-${m.id}`,
        component: comp,
      })
    } else {
      console.warn(`[router] 菜单 ${m.name} 的组件 ${m.component} 不存在`)
    }
  }
  if (!catchallAdded) {
    router.addRoute({ path: '/:pathMatch(.*)*', redirect: '/dashboard' })
    catchallAdded = true
  }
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
  // 根路径不渲染内容：重定向到该角色的第一个可用菜单
  if (to.path === '/') {
    const first = flattenMenus(store.menus)[0]?.path || '/dashboard'
    return { path: first, replace: true }
  }
  return true
})

export default router
