import axios, { AxiosError, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import http, { clearTokens, friendlyHttpError, loadTokens, saveTokens } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { BizCode } from '@/api/system'
import { ElMessage } from 'element-plus'
import router from '@/router'
import zhCN from '@/i18n/zh-CN'
import { setLocale } from '@/i18n'

// http.ts 只用到 ElMessage.error 与 router.push / currentRoute：都换成轻量的桩，
// 不把 element-plus 和整张路由表（含所有页面组件）拖进这一组用例
vi.mock('element-plus', () => ({ ElMessage: { error: vi.fn() } }))
vi.mock('@/router', () => ({
  default: { push: vi.fn(), currentRoute: { value: { path: '/dashboard' } } },
}))

type Call = (config: InternalAxiosRequestConfig, attempt: number) => AxiosResponse

/** 给 axios 实例装一个可编程的适配器：不发网络请求，按调用次序返回预设的响应 */
function respondWith(call: Call) {
  let attempts = 0
  const adapter = vi.fn((config: InternalAxiosRequestConfig) =>
    Promise.resolve().then(() => call(config, ++attempts)),
  )
  http.defaults.adapter = adapter
  return adapter
}

const ok = (data: unknown, config: InternalAxiosRequestConfig): AxiosResponse =>
  ({ data: { code: 0, msg: 'ok', data }, status: 200, statusText: 'OK', headers: {}, config })
const biz = (code: number, msg: string, config: InternalAxiosRequestConfig): AxiosResponse =>
  ({ data: { code, msg, data: null }, status: 200, statusText: 'OK', headers: {}, config })

function httpError(
  status: number,
  data: unknown,
  config: InternalAxiosRequestConfig,
): never {
  throw new AxiosError(`Request failed with status code ${status}`, AxiosError.ERR_BAD_RESPONSE,
    config, {}, { data, status, statusText: '', headers: {}, config })
}

// restoreMocks 会在每个用例前还原 spy：所以 spying 放进 beforeEach，而不是模块顶层
const post = vi.fn()
const toast = vi.mocked(ElMessage.error)
const push = vi.mocked(router.push)

function refreshSucceeds() {
  post.mockResolvedValue({
    data: { code: 0, msg: 'ok', data: { accessToken: 'new-access', refreshToken: 'new-refresh' } },
  } as never)
}

describe('http 实例', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    setLocale('zh-CN')
    post.mockReset()
    vi.spyOn(axios, 'post').mockImplementation(post)
    toast.mockClear()
    push.mockClear()
  })

  describe('请求拦截器', () => {
    it('带上本地保存的 access token，以及界面当前语言', async () => {
      saveTokens({ accessToken: 'the-access', refreshToken: 'the-refresh' })
      setLocale('en-US')
      let sent: InternalAxiosRequestConfig | undefined
      respondWith((config) => { sent = config; return ok(null, config) })

      await http.get('/admin/users')

      expect(sent?.headers.Authorization).toBe('Bearer the-access')
      expect(sent?.headers['Accept-Language']).toBe('en-US') // 后端按它解析业务文案
      expect(sent?.baseURL).toBe('/api')
    })

    it('没有 token 时不带 Authorization 头', async () => {
      let sent: InternalAxiosRequestConfig | undefined
      respondWith((config) => { sent = config; return ok(null, config) })

      await http.get('/admin/auth/login')

      expect(sent?.headers.Authorization).toBeUndefined()
      expect(sent?.headers['Accept-Language']).toBe('zh-CN')
    })
  })

  describe('响应拦截器', () => {
    it('code = 0 时直接把 data 透传给调用方', async () => {
      respondWith((config) => ok({ id: '1', total: 3 }, config))

      await expect(http.get('/admin/users')).resolves.toEqual({ id: '1', total: 3 })
    })

    it('业务失败：弹出服务端文案，并以带 code 的 Error 拒绝（调用方可按 code 分支）', async () => {
      respondWith((config) => biz(400, '用户名已存在', config))

      const error = await http.post('/admin/users', {}).catch((e: Error & { code?: number }) => e)

      expect(error).toBeInstanceOf(Error)
      expect(error.message).toBe('用户名已存在')
      expect(error.code).toBe(400)
      expect(toast).toHaveBeenCalledWith('用户名已存在')
    })

    it('服务端没给文案时用通用提示', async () => {
      respondWith((config) => biz(500, '', config))

      await expect(http.get('/admin/users')).rejects.toThrow(zhCN.http.requestFail)
      expect(toast).toHaveBeenCalledWith(zhCN.http.requestFail)
    })

    it('强制改密（4003）不弹提示：改密弹窗已经盖在页面上', async () => {
      respondWith((config) => biz(BizCode.PASSWORD_CHANGE_REQUIRED, '请先修改初始密码', config))

      const error = await http.get('/admin/users').catch((e: Error & { code?: number }) => e)

      expect(error.code).toBe(BizCode.PASSWORD_CHANGE_REQUIRED)
      expect(error.message).toBe('请先修改初始密码')
      expect(toast).not.toHaveBeenCalled()
    })

    it('需要滑块（4001）原样透出 code，登录页据此弹出滑块', async () => {
      respondWith((config) => biz(BizCode.CAPTCHA_REQUIRED, '请拖动滑块完成图形验证', config))

      await expect(http.post('/admin/auth/login', {})).rejects.toMatchObject({ code: 4001 })
    })
  })

  describe('会话续期', () => {
    it('响应体 code 401：用 refresh token 换新 token 对，重放原请求', async () => {
      saveTokens({ accessToken: 'stale', refreshToken: 'the-refresh' })
      refreshSucceeds()
      const adapter = respondWith((config, attempt) =>
        attempt === 1 ? biz(401, '未登录', config) : ok('payload', config))

      await expect(http.get('/admin/users')).resolves.toBe('payload')

      expect(post).toHaveBeenCalledTimes(1)
      expect(post.mock.calls[0][0]).toBe('/api/admin/auth/refresh')
      expect(post.mock.calls[0][1]).toEqual({ refreshToken: 'the-refresh' })
      expect(adapter).toHaveBeenCalledTimes(2)
      expect(adapter.mock.calls[1][0].headers.Authorization).toBe('Bearer new-access')
      expect(loadTokens()).toEqual({ accessToken: 'new-access', refreshToken: 'new-refresh' })
      expect(toast).not.toHaveBeenCalled()
    })

    it('refresh 也失效：清 token、清上一个账号的菜单与权限、回登录页', async () => {
      saveTokens({ accessToken: 'stale', refreshToken: 'dead' })
      const store = useAuthStore()
      store.userInfo = { id: 2, username: 'ops', nickname: 'ops', perms: ['user:list'] }
      store.loaded = true
      post.mockResolvedValue({ data: { code: 401, msg: 'refresh token 无效', data: null } } as never)
      respondWith((config) => biz(401, '未登录', config))

      await expect(http.get('/admin/users')).rejects.toThrow('未登录')

      expect(loadTokens()).toBeNull()
      expect(store.userInfo).toBeNull()
      expect(store.loaded).toBe(false)
      expect(push).toHaveBeenCalledWith('/login')
    })

    it('refresh 接口直接报错同样回登录页', async () => {
      saveTokens({ accessToken: 'stale', refreshToken: 'dead' })
      post.mockRejectedValue(new Error('Network Error'))
      respondWith((config) => biz(401, '未登录', config))

      await expect(http.get('/admin/users')).rejects.toThrow('未登录')
      expect(push).toHaveBeenCalledWith('/login')
    })

    it('没有 refresh token 可用时直接回登录页，不发续期请求', async () => {
      saveTokens({ accessToken: 'stale', refreshToken: '' })
      respondWith((config) => biz(401, '未登录', config))

      await expect(http.get('/admin/users')).rejects.toThrow('未登录')

      expect(post).not.toHaveBeenCalled()
      expect(loadTokens()).toBeNull()
      expect(push).toHaveBeenCalledWith('/login')
    })

    it('HTTP 状态码 401（网关直接拒绝）：同样续期并重放一次', async () => {
      saveTokens({ accessToken: 'stale', refreshToken: 'the-refresh' })
      refreshSucceeds()
      const adapter = respondWith((config, attempt) =>
        attempt === 1 ? httpError(401, 'Unauthorized', config) : ok('payload', config))

      await expect(http.get('/admin/users')).resolves.toBe('payload')

      expect(post).toHaveBeenCalledTimes(1)
      expect(adapter).toHaveBeenCalledTimes(2)
    })

    it('续期成功后原请求仍是 401：不再无限重放', async () => {
      saveTokens({ accessToken: 'stale', refreshToken: 'the-refresh' })
      refreshSucceeds()
      const adapter = respondWith((config) => httpError(401, 'Unauthorized', config))

      await expect(http.get('/admin/users')).rejects.toThrow()

      expect(adapter).toHaveBeenCalledTimes(2)
      expect(push).toHaveBeenCalledWith('/login')
    })

    it('多个请求同时 401 只触发一次续期', async () => {
      saveTokens({ accessToken: 'stale', refreshToken: 'the-refresh' })
      refreshSucceeds()
      // 前三次是并发的原请求，后三次是各自的重放
      respondWith((config, attempt) => (attempt <= 3 ? biz(401, '未登录', config) : ok('ok', config)))

      const results = await Promise.all([
        http.get('/admin/users'), http.get('/admin/roles'), http.get('/admin/menus'),
      ])

      expect(results).toEqual(['ok', 'ok', 'ok'])
      expect(post).toHaveBeenCalledTimes(1)
    })
  })

  describe('HTTP 层错误', () => {
    it('网关 5xx 且响应体不是 JSON：弹通用文案，不透出 axios 原始 message', async () => {
      respondWith((config) => httpError(502, '<html>502 Bad Gateway</html>', config))

      const error = await http.get('/admin/users').catch((e: Error) => e)

      expect(toast).toHaveBeenCalledWith(zhCN.http.serverError)
      expect(error.message).toBe('Request failed with status code 502') // 调用方仍拿到原始错误，只是不直接展示
    })

    it('网关给出了业务文案（如限流 JSON）时展示它', async () => {
      respondWith((config) => httpError(429, { code: 429, msg: '请求过于频繁，请稍后再试' }, config))

      await expect(http.get('/admin/users')).rejects.toThrow()

      expect(toast).toHaveBeenCalledWith('请求过于频繁，请稍后再试')
    })

    it('带状态码的通用文案里插入状态码', async () => {
      respondWith((config) => httpError(403, 'Forbidden', config))
      await expect(http.get('/admin/users')).rejects.toThrow()
      expect(toast).toHaveBeenLastCalledWith(zhCN.http.httpError.replace('{status}', '403'))
    })
  })

  describe('friendlyHttpError', () => {
    const cases: [unknown, keyof typeof zhCN.http][] = [
      [{ response: { status: 429 } }, 'tooMany'],
      [{ response: { status: 503 } }, 'serverError'],
      [{ response: { status: 404 } }, 'httpError'],
      [{ code: 'ECONNABORTED' }, 'timeout'],
      [new Error('Network Error'), 'networkError'],
    ]

    it.each(cases)('把 %j 翻译成用户可读的文案', (err, key) => {
      expect(friendlyHttpError(err)).toBe(key === 'httpError'
        ? zhCN.http.httpError.replace('{status}', '404')
        : zhCN.http[key])
    })

    it('httpError 的状态码是插进去的，离线有专门的文案', () => {
      expect(friendlyHttpError({ response: { status: 418 } })).toContain('418')
      Object.defineProperty(navigator, 'onLine', { value: false, configurable: true })
      expect(friendlyHttpError(new Error('Network Error'))).toBe(zhCN.http.offline)
      Object.defineProperty(navigator, 'onLine', { value: true, configurable: true })
    })

    it('跟随界面语言', () => {
      setLocale('en-US')
      expect(friendlyHttpError({ response: { status: 404 } })).toContain('404')
      expect(friendlyHttpError({ response: { status: 404 } })).not.toContain('请重试')
    })

    it('服务端 / 网关已经给出文案时原样返回', () => {
      expect(friendlyHttpError({ response: { status: 502, data: { msg: '服务暂不可用' } } })).toBe('服务暂不可用')
    })
  })

  it('本地 token 存取', () => {
    expect(loadTokens()).toBeNull()

    saveTokens({ accessToken: 'a', refreshToken: 'r' })
    expect(loadTokens()).toEqual({ accessToken: 'a', refreshToken: 'r' })
    expect(localStorage.getItem('iam_admin_token')).toBe('{"accessToken":"a","refreshToken":"r"}')

    clearTokens()
    expect(loadTokens()).toBeNull()
  })

  it('存坏了的 token 当作没有', () => {
    localStorage.setItem('iam_admin_token', '{not json')
    expect(loadTokens()).toBeNull()
  })
})
