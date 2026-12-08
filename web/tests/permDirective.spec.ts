import { createApp, defineComponent } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { permDirective } from '@/directives/perm'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/api/system', () => ({
  authApi: { me: vi.fn(), menus: vi.fn(), logout: vi.fn() },
}))
vi.mock('@/api/http', () => ({ loadTokens: vi.fn(), clearTokens: vi.fn() }))
vi.mock('@/router', () => ({ resetDynamicRoutes: vi.fn() }))

// 用原生 createApp 挂载，不引入 @vue/test-utils（它的依赖链会带进 npm audit 的告警）
const Panel = defineComponent({
  template: `
    <div>
      <button v-perm="'user:create'" data-test="create">新建</button>
      <button v-perm="'user:delete'" data-test="delete">删除</button>
      <button data-test="always">查看</button>
    </div>
  `,
})

function mountPanel(): HTMLElement {
  const host = document.createElement('div')
  document.body.appendChild(host)
  createApp(Panel).directive('perm', permDirective).mount(host)
  return host
}

function signIn(perms: string[]) {
  useAuthStore().userInfo = { id: 2, username: 'ops', nickname: 'ops', perms }
}

describe('v-perm', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    document.body.innerHTML = ''
  })

  it('没有对应权限点时，元素直接从 DOM 里移除（不是隐藏）', () => {
    signIn(['user:list'])

    const panel = mountPanel()

    expect(panel.querySelector('[data-test="create"]')).toBeNull()
    expect(panel.querySelector('[data-test="delete"]')).toBeNull()
    expect(panel.querySelector('[data-test="always"]')).not.toBeNull()
    expect(panel.querySelectorAll('button')).toHaveLength(1)
  })

  it('有权限点时保留元素', () => {
    signIn(['user:create'])

    const panel = mountPanel()

    expect(panel.querySelector('[data-test="create"]')).not.toBeNull()
    expect(panel.querySelector('[data-test="delete"]')).toBeNull()
  })

  it('super_admin 的 "*" 让所有按钮可见', () => {
    signIn(['*'])

    expect(mountPanel().querySelectorAll('button')).toHaveLength(3)
  })

  it('还没拿到用户信息时，带权限点的元素一律移除，不带 v-perm 的不受影响', () => {
    const panel = mountPanel()

    expect(panel.querySelector('[data-test="create"]')).toBeNull()
    expect(panel.querySelector('[data-test="always"]')).not.toBeNull()
    expect(panel.querySelectorAll('button')).toHaveLength(1)
  })
})
